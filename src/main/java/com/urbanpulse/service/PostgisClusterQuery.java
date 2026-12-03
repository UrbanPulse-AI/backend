package com.urbanpulse.service;

import com.urbanpulse.api.ComplaintCluster;
import com.urbanpulse.model.Category;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

import javax.sql.DataSource;
import java.sql.Connection;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Duplicate clustering pushed down to PostGIS.
 *
 * Points are projected to Web Mercator (EPSG:3857) and clustered with
 * {@code ST_ClusterDBSCAN(eps, minpoints := 2)} per category. Mercator stretches
 * distances by 1/cos(latitude), so eps is the radius scaled by that factor at the
 * mean latitude of the complaints, which is accurate to well under 1% across a city.
 */
@Component
public class PostgisClusterQuery {

    private static final Logger log = LoggerFactory.getLogger(PostgisClusterQuery.class);

    private static final String CLUSTER_SQL = """
            WITH scoped AS (
                SELECT id, category, latitude, longitude
                FROM complaints
                WHERE (CAST(? AS varchar) IS NULL OR department = ?)
            ), ref AS (
                SELECT COALESCE(AVG(latitude), 0) AS lat FROM scoped
            ), labelled AS (
                SELECT s.id, s.category, s.latitude, s.longitude,
                       ST_ClusterDBSCAN(
                           ST_Transform(ST_SetSRID(ST_MakePoint(s.longitude, s.latitude), 4326), 3857),
                           eps := ? / GREATEST(COS(RADIANS((SELECT lat FROM ref))), 0.01),
                           minpoints := 2
                       ) OVER (PARTITION BY s.category) AS cluster_id
                FROM scoped s
            )
            SELECT id, category, latitude, longitude, cluster_id
            FROM labelled
            WHERE cluster_id IS NOT NULL
            ORDER BY category, cluster_id, id
            """;

    private final JdbcTemplate jdbc;
    private final DataSource dataSource;

    public PostgisClusterQuery(JdbcTemplate jdbc, DataSource dataSource) {
        this.jdbc = jdbc;
        this.dataSource = dataSource;
    }

    /** True when the database is PostgreSQL with the postgis extension installed. */
    public boolean isAvailable() {
        try (Connection c = dataSource.getConnection()) {
            if (!"PostgreSQL".equalsIgnoreCase(c.getMetaData().getDatabaseProductName())) {
                return false;
            }
        } catch (SQLException e) {
            log.warn("Could not inspect the database; clustering in Java", e);
            return false;
        }
        Integer n = jdbc.queryForObject("SELECT COUNT(*) FROM pg_extension WHERE extname = 'postgis'", Integer.class);
        boolean available = n != null && n > 0;
        log.info("Duplicate clustering engine: {}", available ? "PostGIS ST_ClusterDBSCAN" : "Java (no PostGIS extension)");
        return available;
    }

    /** Clusters of 2+ same-category complaints; department null means every department. */
    public List<ComplaintCluster> clusters(double radiusMeters, String department) {
        record Row(long id, Category category, double lat, double lon, int clusterId) {
        }
        List<Row> rows = jdbc.query(CLUSTER_SQL,
                (rs, i) -> new Row(rs.getLong("id"), Category.valueOf(rs.getString("category")),
                        rs.getDouble("latitude"), rs.getDouble("longitude"), rs.getInt("cluster_id")),
                department, department, radiusMeters);

        Map<String, List<Row>> groups = new LinkedHashMap<>();
        for (Row r : rows) {
            groups.computeIfAbsent(r.category() + "#" + r.clusterId(), k -> new ArrayList<>()).add(r);
        }
        List<ComplaintCluster> clusters = new ArrayList<>();
        for (List<Row> g : groups.values()) {
            if (g.size() < 2) {
                continue;
            }
            double lat = g.stream().mapToDouble(Row::lat).average().orElse(0);
            double lon = g.stream().mapToDouble(Row::lon).average().orElse(0);
            clusters.add(new ComplaintCluster(g.get(0).category(), lat, lon, g.stream().map(Row::id).toList()));
        }
        return clusters;
    }
}

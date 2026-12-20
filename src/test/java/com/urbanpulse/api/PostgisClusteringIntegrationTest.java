package com.urbanpulse.api;

import com.urbanpulse.model.Complaint;
import com.urbanpulse.service.ClusteringService;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.client.TestRestTemplate;
import org.springframework.core.ParameterizedTypeReference;
import org.springframework.http.HttpMethod;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.utility.DockerImageName;

import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Runs against the same PostGIS image as docker-compose: Flyway creates the
 * schema and enables PostGIS, and duplicate clustering runs as
 * ST_ClusterDBSCAN in the database. Skipped when Docker is not available.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@Testcontainers(disabledWithoutDocker = true)
class PostgisClusteringIntegrationTest {

    @Container
    static final PostgreSQLContainer<?> POSTGIS = new PostgreSQLContainer<>(
            DockerImageName.parse("postgis/postgis:16-3.4").asCompatibleSubstituteFor("postgres"));

    @DynamicPropertySource
    static void datasource(DynamicPropertyRegistry registry) {
        registry.add("spring.datasource.url", POSTGIS::getJdbcUrl);
        registry.add("spring.datasource.username", POSTGIS::getUsername);
        registry.add("spring.datasource.password", POSTGIS::getPassword);
        registry.add("urbanpulse.sla.escalation.enabled", () -> "false");
    }

    @Autowired
    private TestRestTemplate rest;

    @Autowired
    private ClusteringService clustering;

    @Autowired
    private JdbcTemplate jdbc;

    private long file(String description, String category, double lat, double lon) {
        return rest.postForEntity("/api/complaints", Map.of("description", description, "category", category,
                "latitude", lat, "longitude", lon), Complaint.class).getBody().getId();
    }

    @Test
    void flywayEnablesPostgisAndClusteringRunsInTheDatabase() {
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM pg_extension WHERE extname = 'postgis'", Integer.class))
                .isEqualTo(1);
        assertThat(jdbc.queryForList("SELECT version FROM flyway_schema_history WHERE success ORDER BY installed_rank",
                String.class)).containsExactly("1", "2", "3", "4", "5");
        assertThat(clustering.engine()).isEqualTo("postgis");

        // A chain A-B-C where A and C are ~180 m apart but each hop is ~90 m: single linkage joins all three.
        long a = file("Pothole A", "POTHOLE", 30.35400, 76.36600);
        long b = file("Pothole B", "POTHOLE", 30.35481, 76.36600);
        long c = file("Pothole C", "POTHOLE", 30.35562, 76.36600);
        file("Pothole far away", "POTHOLE", 30.36500, 76.36600);
        file("Garbage on top of pothole A", "GARBAGE", 30.35400, 76.36600);
        long g1 = file("Garbage 1", "GARBAGE", 30.34000, 76.38000);
        long g2 = file("Garbage 2", "GARBAGE", 30.34050, 76.38000);

        List<Map<String, Object>> clusters = rest.exchange("/api/complaints/clusters?radiusMeters=100", HttpMethod.GET,
                null, new ParameterizedTypeReference<List<Map<String, Object>>>() {
                }).getBody();

        assertThat(clusters).hasSize(2);
        Map<String, List<Long>> byCategory = new java.util.HashMap<>();
        for (Map<String, Object> cl : clusters) {
            byCategory.put((String) cl.get("category"),
                    ((List<?>) cl.get("complaintIds")).stream().map(id -> ((Number) id).longValue()).toList());
        }
        assertThat(byCategory.get("POTHOLE")).containsExactlyInAnyOrder(a, b, c);
        assertThat(byCategory.get("GARBAGE")).containsExactlyInAnyOrder(g1, g2);

        // Below the hop distance nothing links.
        assertThat(rest.exchange("/api/complaints/clusters?radiusMeters=40", HttpMethod.GET, null,
                new ParameterizedTypeReference<List<Map<String, Object>>>() {
                }).getBody()).isEmpty();
    }

    @Test
    void statusHistoryHasARealForeignKey() {
        Integer fks = jdbc.queryForObject("""
                SELECT COUNT(*) FROM information_schema.table_constraints
                WHERE table_name = 'status_history' AND constraint_type = 'FOREIGN KEY'""", Integer.class);
        assertThat(fks).isEqualTo(1);
    }
}

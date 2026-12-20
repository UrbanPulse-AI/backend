package com.urbanpulse.service;

import com.urbanpulse.api.ComplaintCluster;
import com.urbanpulse.cache.CacheNames;
import com.urbanpulse.cache.SafeCache;
import com.urbanpulse.model.Category;
import com.urbanpulse.model.Complaint;
import com.urbanpulse.repository.ComplaintRepository;
import com.urbanpulse.security.AccessScope;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

/**
 * Groups likely-duplicate complaints by location so the same pothole reported
 * five times shows up as one accountable item instead of five.
 *
 * Two engines with the same single-linkage semantics:
 * <ul>
 *   <li><b>postgis</b>: {@code ST_ClusterDBSCAN(..., minpoints := 2)} runs inside
 *       PostgreSQL, partitioned by category (see {@link PostgisClusterQuery}).
 *       DBSCAN with minpoints 2 links any two points within eps, which is exactly
 *       single-linkage clustering.</li>
 *   <li><b>java</b>: union-find over haversine distances in application code, used
 *       on H2 (tests, demo) and on PostgreSQL without PostGIS.</li>
 * </ul>
 * {@code urbanpulse.clustering.engine=auto} (default) picks PostGIS when the
 * database has the extension installed.
 */
@Service
public class ClusteringService {

    private final ComplaintRepository repository;
    private final AccessScope scope;
    private final PostgisClusterQuery postgis;
    private final String engineSetting;
    private final SafeCache cache;
    private volatile Boolean usePostgis;

    public ClusteringService(ComplaintRepository repository, AccessScope scope, PostgisClusterQuery postgis,
                             @org.springframework.beans.factory.annotation.Value("${urbanpulse.clustering.engine:auto}")
                             String engineSetting, SafeCache cache) {
        this.repository = repository;
        this.scope = scope;
        this.postgis = postgis;
        this.cache = cache;
        this.engineSetting = engineSetting.trim().toLowerCase(java.util.Locale.ROOT);
        if (!List.of("auto", "postgis", "java").contains(this.engineSetting)) {
            throw new IllegalStateException("urbanpulse.clustering.engine must be auto, postgis or java");
        }
    }

    /** "postgis" or "java": the engine the next request will use. */
    public String engine() {
        Boolean decided = usePostgis;
        if (decided == null) {
            decided = switch (engineSetting) {
                case "java" -> false;
                case "postgis" -> {
                    if (!postgis.isAvailable()) {
                        throw new IllegalStateException("urbanpulse.clustering.engine=postgis but the database has no PostGIS");
                    }
                    yield true;
                }
                default -> postgis.isAvailable();
            };
            usePostgis = decided;
        }
        return decided ? "postgis" : "java";
    }

    /**
     * Find clusters of 2+ same-category complaints that are mutually reachable
     * within {@code radiusMeters} (single-linkage: A-B-C cluster together even
     * if A and C alone are farther apart than the radius, as long as B bridges them).
     */
    public List<ComplaintCluster> findDuplicateClusters(double radiusMeters) {
        if (!(radiusMeters > 0) || radiusMeters > 10_000) {
            throw new IllegalArgumentException("radiusMeters must be greater than 0 and at most 10000");
        }
        // Key = who may see what + the radius: different radii give different clusters.
        String key = scope.cacheKey() + "|r=" + java.math.BigDecimal.valueOf(radiusMeters).stripTrailingZeros().toPlainString();
        return cache.getOrLoadVersioned(CacheNames.CLUSTERS, key, () -> List.copyOf(computeClusters(radiusMeters)));
    }

    private List<ComplaintCluster> computeClusters(double radiusMeters) {
        if ("postgis".equals(engine())) {
            String department = null;
            if (scope.isRestricted()) {
                department = scope.department().orElse(null);
                if (department == null) {
                    return List.of();
                }
            }
            return postgis.clusters(radiusMeters, department);
        }
        List<ComplaintCluster> clusters = new ArrayList<>();

        Map<Category, List<Complaint>> byCategory = repository.findAll().stream()
                .filter(scope::allows)
                .collect(Collectors.groupingBy(Complaint::getCategory));

        for (Map.Entry<Category, List<Complaint>> entry : byCategory.entrySet()) {
            clusters.addAll(clusterWithinCategory(entry.getKey(), entry.getValue(), radiusMeters));
        }
        return clusters;
    }

    private List<ComplaintCluster> clusterWithinCategory(Category category, List<Complaint> complaints, double radiusMeters) {
        int n = complaints.size();
        int[] parent = new int[n];
        for (int i = 0; i < n; i++) {
            parent[i] = i;
        }

        for (int i = 0; i < n; i++) {
            for (int j = i + 1; j < n; j++) {
                Complaint a = complaints.get(i);
                Complaint b = complaints.get(j);
                double distance = GeoUtils.distanceMeters(
                        a.getLatitude(), a.getLongitude(), b.getLatitude(), b.getLongitude());
                if (distance <= radiusMeters) {
                    union(parent, i, j);
                }
            }
        }

        Map<Integer, List<Complaint>> groups = new HashMap<>();
        for (int i = 0; i < n; i++) {
            groups.computeIfAbsent(find(parent, i), k -> new ArrayList<>()).add(complaints.get(i));
        }

        List<ComplaintCluster> clusters = new ArrayList<>();
        for (List<Complaint> group : groups.values()) {
            if (group.size() < 2) {
                continue;
            }
            double avgLat = group.stream().mapToDouble(Complaint::getLatitude).average().orElse(0);
            double avgLon = group.stream().mapToDouble(Complaint::getLongitude).average().orElse(0);
            List<Long> ids = group.stream().map(Complaint::getId).collect(Collectors.toList());
            clusters.add(new ComplaintCluster(category, avgLat, avgLon, ids));
        }
        return clusters;
    }

    private int find(int[] parent, int i) {
        while (parent[i] != i) {
            parent[i] = parent[parent[i]];
            i = parent[i];
        }
        return i;
    }

    private void union(int[] parent, int i, int j) {
        int rootI = find(parent, i);
        int rootJ = find(parent, j);
        if (rootI != rootJ) {
            parent[rootI] = rootJ;
        }
    }
}

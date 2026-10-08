package com.urbanpulse.service;

import com.urbanpulse.api.ComplaintCluster;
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
 * Implementation note: this runs single-linkage clustering (union-find over a
 * haversine distance threshold) in application code rather than a PostGIS
 * spatial query, since the skeleton doesn't have a live Postgres/PostGIS
 * instance to develop and test against yet. Correct for small complaint
 * volumes; should move to PostGIS ST_ClusterDBSCAN once the app has a real
 * database — same grouping semantics, just pushed down to SQL.
 */
@Service
public class ClusteringService {

    private final ComplaintRepository repository;
    private final AccessScope scope;

    public ClusteringService(ComplaintRepository repository, AccessScope scope) {
        this.repository = repository;
        this.scope = scope;
    }

    /**
     * Find clusters of 2+ same-category complaints that are mutually reachable
     * within {@code radiusMeters} (single-linkage: A-B-C cluster together even
     * if A and C alone are farther apart than the radius, as long as B bridges them).
     */
    public List<ComplaintCluster> findDuplicateClusters(double radiusMeters) {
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

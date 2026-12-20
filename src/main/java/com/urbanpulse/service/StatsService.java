package com.urbanpulse.service;

import com.urbanpulse.api.ComplaintStats;
import com.urbanpulse.cache.CacheNames;
import com.urbanpulse.cache.SafeCache;
import com.urbanpulse.model.Category;
import com.urbanpulse.model.Complaint;
import com.urbanpulse.model.Status;
import com.urbanpulse.repository.ComplaintRepository;
import com.urbanpulse.security.AccessScope;
import org.springframework.stereotype.Service;

import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Computes dashboard-level accountability metrics. Aggregates in memory,
 * which is fine at municipal-pilot volumes; push down to SQL GROUP BY if the
 * table grows large.
 */
@Service
public class StatsService {

    private final ComplaintRepository repository;
    private final AccessScope scope;
    private final SafeCache cache;

    public StatsService(ComplaintRepository repository, AccessScope scope, SafeCache cache) {
        this.repository = repository;
        this.scope = scope;
        this.cache = cache;
    }

    /** Cached for a short TTL per visibility scope (an official only ever gets their own department's entry). */
    public ComplaintStats compute() {
        return cache.getOrLoadVersioned(CacheNames.STATS, scope.cacheKey(), () -> compute(Instant.now()));
    }

    ComplaintStats compute(Instant now) {
        // An OFFICIAL's numbers cover only their own department.
        List<Complaint> all = repository.findAll().stream().filter(scope::allows).toList();

        Map<String, Long> byStatus = new LinkedHashMap<>();
        for (Status s : Status.values()) {
            byStatus.put(s.name(), 0L);
        }
        Map<String, Long> byCategory = new LinkedHashMap<>();
        for (Category c : Category.values()) {
            byCategory.put(c.name(), 0L);
        }
        Map<String, Long> byDepartment = new LinkedHashMap<>();

        long overdue = 0;
        long escalated = 0;
        long resolved = 0;
        long resolvedWithinSla = 0;

        for (Complaint c : all) {
            byStatus.merge(c.getStatus().name(), 1L, Long::sum);
            byCategory.merge(c.getCategory().name(), 1L, Long::sum);
            String dept = c.getDepartment() == null ? "Unassigned" : c.getDepartment();
            byDepartment.merge(dept, 1L, Long::sum);

            if (c.getStatus() == Status.RESOLVED) {
                resolved++;
                if (c.getSlaDeadline() != null && c.getResolvedAt() != null
                        && !c.getResolvedAt().isAfter(c.getSlaDeadline())) {
                    resolvedWithinSla++;
                }
            } else {
                if (c.getSlaDeadline() != null && c.getSlaDeadline().isBefore(now)) {
                    overdue++;
                }
                if (c.getEscalatedAt() != null) {
                    escalated++;
                }
            }
        }

        Double rate = resolved == 0 ? null : (double) resolvedWithinSla / resolved;
        return new ComplaintStats(all.size(), byStatus, byCategory, byDepartment,
                overdue, escalated, resolved, resolvedWithinSla, rate);
    }
}

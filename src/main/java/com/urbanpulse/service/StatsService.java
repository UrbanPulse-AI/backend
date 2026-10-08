package com.urbanpulse.service;

import com.urbanpulse.api.ComplaintStats;
import com.urbanpulse.model.Category;
import com.urbanpulse.model.Complaint;
import com.urbanpulse.model.Status;
import com.urbanpulse.repository.ComplaintRepository;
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

    public StatsService(ComplaintRepository repository) {
        this.repository = repository;
    }

    public ComplaintStats compute() {
        return compute(Instant.now());
    }

    ComplaintStats compute(Instant now) {
        List<Complaint> all = repository.findAll();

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

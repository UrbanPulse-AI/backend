package com.urbanpulse.api;

import java.util.Map;

/**
 * Aggregate accountability numbers for the dashboard.
 *
 * @param total                 all complaints
 * @param byStatus              count per status (every status present, zero if none)
 * @param byCategory            count per category (every category present)
 * @param byDepartment          count per department
 * @param overdue               open complaints past their SLA deadline
 * @param escalated             open complaints the SLA job has escalated
 * @param resolved              complaints currently RESOLVED
 * @param resolvedWithinSla     resolved on or before their SLA deadline
 * @param slaComplianceRate     resolvedWithinSla / resolved in [0,1]; null until something is resolved
 */
public record ComplaintStats(
        long total,
        Map<String, Long> byStatus,
        Map<String, Long> byCategory,
        Map<String, Long> byDepartment,
        long overdue,
        long escalated,
        long resolved,
        long resolvedWithinSla,
        Double slaComplianceRate) {
}

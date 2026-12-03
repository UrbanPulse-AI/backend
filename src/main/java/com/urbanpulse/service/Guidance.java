package com.urbanpulse.service;

import java.util.List;

/**
 * What a citizen should do next once a complaint is routed: which office to
 * visit, what to say there, and what to bring.
 *
 * @param trackingId the complaint id, used as the tracking id
 * @param department the department the complaint was routed to
 * @param ward       the ward the complaint lies in, or null when it is outside every known ward
 * @param office     the office to visit
 * @param script     a ready-made message referencing the tracking id and filing date
 * @param checklist  things to bring
 * @param sampleData true while the office details are placeholders
 * @param note       explanation shown when {@code sampleData} is true; otherwise null
 */
public record Guidance(Long trackingId, String department, String ward, Office office, String script,
                       List<String> checklist, boolean sampleData, String note) {

    /** An office a citizen can visit. */
    public record Office(String name, String address, double latitude, double longitude, String hours) {
    }
}

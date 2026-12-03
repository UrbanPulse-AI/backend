package com.urbanpulse.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.urbanpulse.model.Complaint;
import org.springframework.stereotype.Service;

import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Builds the "where do I go and what do I say" guidance for a complaint from
 * {@code guidance/guidance-data.json}.
 *
 * The office is chosen by location: the ward whose boundary contains the
 * complaint (point-in-polygon), then that department's city-wide office, then a
 * default office. The ward boundaries and office details shipped in the JSON are
 * sample placeholder data until real municipal data replaces them.
 */
@Service
public class GuidanceService {

    static final String DATA_RESOURCE = "/guidance/guidance-data.json";
    private static final String FALLBACK_OFFICE = "default";
    private static final DateTimeFormatter DATE =
            DateTimeFormatter.ofPattern("d MMM yyyy", Locale.ENGLISH).withZone(ZoneId.of("Asia/Kolkata"));

    /** Shape of the JSON data file. */
    record GuidanceData(boolean sampleData, String note, String maintainerNote, List<Ward> wards,
                        Map<String, Guidance.Office> offices, String scriptTemplate, List<String> checklist) {
    }

    /** A ward: a boundary ring of [latitude, longitude] points and its offices by department. */
    record Ward(String name, List<double[]> polygon, Map<String, Guidance.Office> offices) {

        boolean contains(double lat, double lon) {
            boolean inside = false;
            for (int i = 0, j = polygon.size() - 1; i < polygon.size(); j = i++) {
                double[] a = polygon.get(i);
                double[] b = polygon.get(j);
                if ((a[0] > lat) != (b[0] > lat)
                        && lon < (b[1] - a[1]) * (lat - a[0]) / (b[0] - a[0]) + a[1]) {
                    inside = !inside;
                }
            }
            return inside;
        }
    }

    private final GuidanceData data;

    public GuidanceService(ObjectMapper mapper) {
        try (InputStream in = GuidanceService.class.getResourceAsStream(DATA_RESOURCE)) {
            if (in == null) {
                throw new IllegalStateException("Guidance data not found on classpath: " + DATA_RESOURCE);
            }
            this.data = mapper.readValue(in, GuidanceData.class);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
        if (!data.offices().containsKey(FALLBACK_OFFICE)) {
            throw new IllegalStateException("Guidance data must define a \"" + FALLBACK_OFFICE + "\" office");
        }
    }

    /** The ward containing this point, if any. */
    Ward wardAt(double lat, double lon) {
        if (data.wards() == null) {
            return null;
        }
        return data.wards().stream().filter(w -> w.polygon() != null && w.polygon().size() >= 3 && w.contains(lat, lon))
                .findFirst().orElse(null);
    }

    public Guidance forComplaint(Complaint c) {
        return forComplaint(c, String.valueOf(c.getId()));
    }

    /**
     * Same, with {@code trackingRef} as the id quoted in the script and checklist: the
     * public portal passes the ticket id, which only the citizen holds; the logged-in
     * API passes the plain complaint id so other citizens never learn a ticket id.
     */
    public Guidance forComplaint(Complaint c, String trackingRef) {
        Ward ward = wardAt(c.getLatitude(), c.getLongitude());
        Guidance.Office office = null;
        if (ward != null && ward.offices() != null) {
            office = ward.offices().get(c.getDepartment());
        }
        if (office == null) {
            office = data.offices().getOrDefault(c.getDepartment(), data.offices().get(FALLBACK_OFFICE));
        }
        String trackingId = trackingRef;
        String script = fill(data.scriptTemplate(), c, trackingId);
        List<String> checklist = data.checklist().stream().map(item -> fill(item, c, trackingId)).toList();
        return new Guidance(c.getId(), c.getDepartment(), ward == null ? null : ward.name(), office, script, checklist,
                data.sampleData(), data.sampleData() ? data.note() : null);
    }

    private String fill(String template, Complaint c, String trackingId) {
        return template
                .replace("{trackingId}", trackingId)
                .replace("{filedDate}", DATE.format(c.getCreatedAt()))
                .replace("{category}", c.getCategory().name().toLowerCase(Locale.ROOT).replace('_', ' '))
                .replace("{location}", String.format(Locale.ROOT, "%.5f, %.5f", c.getLatitude(), c.getLongitude()))
                .replace("{status}", c.getStatus().name().toLowerCase(Locale.ROOT).replace('_', ' '));
    }
}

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
 * WORK IN PROGRESS: there is one office per department. The report's design
 * picks the office by the citizen's ward (Ward and Office tables with PostGIS
 * boundaries); that is not built, and the office data is sample placeholder data.
 */
@Service
public class GuidanceService {

    static final String DATA_RESOURCE = "/guidance/guidance-data.json";
    private static final String FALLBACK_OFFICE = "default";
    private static final DateTimeFormatter DATE =
            DateTimeFormatter.ofPattern("d MMM yyyy", Locale.ENGLISH).withZone(ZoneId.of("Asia/Kolkata"));

    /** Shape of the JSON data file. */
    record GuidanceData(boolean sampleData, String note, String maintainerNote,
                        Map<String, Guidance.Office> offices, String scriptTemplate, List<String> checklist) {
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

    public Guidance forComplaint(Complaint c) {
        Guidance.Office office = data.offices().getOrDefault(c.getDepartment(), data.offices().get(FALLBACK_OFFICE));
        String trackingId = String.valueOf(c.getId());
        String script = fill(data.scriptTemplate(), c, trackingId);
        List<String> checklist = data.checklist().stream().map(item -> fill(item, c, trackingId)).toList();
        return new Guidance(c.getId(), c.getDepartment(), office, script, checklist,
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

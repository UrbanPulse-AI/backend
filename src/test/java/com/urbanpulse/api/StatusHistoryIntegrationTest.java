package com.urbanpulse.api;

import com.urbanpulse.model.Complaint;
import com.urbanpulse.model.Status;
import com.urbanpulse.model.StatusHistoryEntry;
import com.urbanpulse.repository.ComplaintRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.client.TestRestTemplate;
import org.springframework.core.ParameterizedTypeReference;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.test.context.ActiveProfiles;

import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

/** The per-complaint status audit trail (GET /api/complaints/{id}/history). */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@ActiveProfiles("test")
class StatusHistoryIntegrationTest {

    private static final ParameterizedTypeReference<List<Map<String, Object>>> ROWS = new ParameterizedTypeReference<>() {
    };

    @Autowired
    private TestRestTemplate rest;

    @Autowired
    private ComplaintRepository repository;

    @BeforeEach
    void clean() {
        repository.deleteAll();
    }

    private Complaint file() {
        return rest.postForEntity("/api/complaints", Map.of("description", "Pothole on the road",
                "category", "POTHOLE", "latitude", 30.35, "longitude", 76.36), Complaint.class).getBody();
    }

    private void move(Long id, Status to) {
        rest.exchange("/api/complaints/" + id + "/status", HttpMethod.PATCH,
                new HttpEntity<>(Map.of("status", to.name())), String.class);
    }

    private List<Map<String, Object>> history(Long id) {
        ResponseEntity<List<Map<String, Object>>> r =
                rest.exchange("/api/complaints/" + id + "/history", HttpMethod.GET, null, ROWS);
        assertThat(r.getStatusCode()).isEqualTo(HttpStatus.OK);
        return r.getBody();
    }

    @Test
    void filingWritesTheFirstHistoryEntry() {
        Complaint c = file();

        List<Map<String, Object>> rows = history(c.getId());

        assertThat(rows).hasSize(1);
        assertThat(rows.get(0).get("fromStatus")).isNull();
        assertThat(rows.get(0).get("toStatus")).isEqualTo("RECEIVED");
        assertThat(rows.get(0).get("changedAt")).isNotNull();
    }

    @Test
    void everyTransitionIsRecordedInOrderIncludingReopen() {
        Complaint c = file();
        move(c.getId(), Status.ASSIGNED);
        move(c.getId(), Status.IN_PROGRESS);
        move(c.getId(), Status.RESOLVED);
        move(c.getId(), Status.IN_PROGRESS); // reopen

        List<Map<String, Object>> rows = history(c.getId());

        assertThat(rows).extracting(r -> r.get("toStatus"))
                .containsExactly("RECEIVED", "ASSIGNED", "IN_PROGRESS", "RESOLVED", "IN_PROGRESS");
        assertThat(rows).extracting(r -> r.get("fromStatus"))
                .containsExactly(null, "RECEIVED", "ASSIGNED", "IN_PROGRESS", "RESOLVED");
    }

    @Test
    void rejectedTransitionLeavesNoHistoryEntry() {
        Complaint c = file();
        move(c.getId(), Status.RESOLVED); // illegal skip: 409

        assertThat(history(c.getId())).hasSize(1);
    }

    @Test
    void historyOfUnknownComplaintIs404() {
        ResponseEntity<String> r = rest.getForEntity("/api/complaints/999999/history", String.class);

        assertThat(r.getStatusCode()).isEqualTo(HttpStatus.NOT_FOUND);
    }

    @Test
    void historyEntryTypeIsExposedAsPlainJsonFields() {
        Complaint c = file();

        StatusHistoryEntry[] rows = rest.getForObject("/api/complaints/" + c.getId() + "/history", StatusHistoryEntry[].class);

        assertThat(rows).hasSize(1);
        assertThat(rows[0].getToStatus()).isEqualTo(Status.RECEIVED);
        assertThat(rows[0].getComplaintId()).isEqualTo(c.getId());
    }
}

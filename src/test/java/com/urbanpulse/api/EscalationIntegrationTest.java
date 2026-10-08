package com.urbanpulse.api;

import com.urbanpulse.model.Category;
import com.urbanpulse.model.Complaint;
import com.urbanpulse.model.Status;
import com.urbanpulse.repository.ComplaintRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.client.TestRestTemplate;
import org.springframework.core.ParameterizedTypeReference;
import org.springframework.http.HttpMethod;
import org.springframework.test.context.ActiveProfiles;

import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

/** SLA escalation via the manual endpoint (the scheduler is disabled in the test profile). */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@ActiveProfiles("test")
class EscalationIntegrationTest {

    @Autowired
    private TestRestTemplate rest;

    @Autowired
    private ComplaintRepository repository;

    @BeforeEach
    void clean() {
        repository.deleteAll();
    }

    private Complaint seed(String description, Status status, Duration deadlineFromNow) {
        Complaint c = new Complaint();
        c.setDescription(description);
        c.setCategory(Category.POTHOLE);
        c.setDepartment("Public Works Department");
        c.setStatus(status);
        c.setLatitude(30.35);
        c.setLongitude(76.36);
        c.setCreatedAt(Instant.now().minus(Duration.ofDays(10)));
        c.setSlaDeadline(Instant.now().plus(deadlineFromNow));
        return repository.save(c);
    }

    @SuppressWarnings("unchecked")
    private Map<String, Object> escalate() {
        return rest.postForObject("/api/complaints/escalate-overdue", null, Map.class);
    }

    @Test
    void escalatesOnlyOpenOverdueComplaints() {
        Complaint overdueOpen = seed("overdue open", Status.IN_PROGRESS, Duration.ofDays(-2));
        Complaint overdueNew = seed("overdue new", Status.RECEIVED, Duration.ofHours(-1));
        Complaint notDue = seed("not due yet", Status.RECEIVED, Duration.ofDays(2));
        Complaint resolvedLate = seed("resolved though late", Status.RESOLVED, Duration.ofDays(-3));

        Map<String, Object> result = escalate();

        assertThat(result.get("escalated")).isEqualTo(2);
        assertThat(repository.findById(overdueOpen.getId()).orElseThrow().getEscalatedAt()).isNotNull();
        assertThat(repository.findById(overdueNew.getId()).orElseThrow().getEscalatedTo())
                .isEqualTo("Supervisor, Public Works Department");
        assertThat(repository.findById(notDue.getId()).orElseThrow().getEscalatedAt()).isNull();
        assertThat(repository.findById(resolvedLate.getId()).orElseThrow().getEscalatedAt()).isNull();
    }

    @Test
    void escalationIsIdempotent() {
        seed("overdue", Status.ASSIGNED, Duration.ofDays(-1));

        assertThat(escalate().get("escalated")).isEqualTo(1);
        Instant first = repository.findAll().get(0).getEscalatedAt();

        assertThat(escalate().get("escalated")).isEqualTo(0);
        assertThat(repository.findAll().get(0).getEscalatedAt()).isEqualTo(first);
    }

    @Test
    void escalatedListAndStatsReflectEscalations() {
        seed("overdue a", Status.RECEIVED, Duration.ofDays(-1));
        seed("overdue b", Status.RECEIVED, Duration.ofDays(-2));
        seed("fine", Status.RECEIVED, Duration.ofDays(1));
        escalate();

        List<Complaint> escalated = rest.exchange("/api/complaints/escalated", HttpMethod.GET, null,
                new ParameterizedTypeReference<List<Complaint>>() {
                }).getBody();
        ComplaintStats stats = rest.getForObject("/api/complaints/stats", ComplaintStats.class);

        assertThat(escalated).extracting(Complaint::getDescription).containsExactlyInAnyOrder("overdue a", "overdue b");
        assertThat(stats.escalated()).isEqualTo(2);
        assertThat(stats.overdue()).isEqualTo(2);
    }

    @Test
    void resolvingAnEscalatedComplaintRemovesItFromTheOpenEscalatedCount() {
        Complaint c = seed("overdue", Status.IN_PROGRESS, Duration.ofDays(-1));
        escalate();

        rest.patchForObject("/api/complaints/" + c.getId() + "/status", Map.of("status", "RESOLVED"), String.class);

        ComplaintStats stats = rest.getForObject("/api/complaints/stats", ComplaintStats.class);
        assertThat(stats.escalated()).isZero();
        // ...but the complaint still remembers that it was escalated.
        assertThat(repository.findById(c.getId()).orElseThrow().getEscalatedAt()).isNotNull();
    }
}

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
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.test.context.ActiveProfiles;

import java.time.Duration;
import java.time.Instant;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Filtering, overdue (SLA breach) listing, and dashboard stats.
 * Complaints are seeded straight into the repository so deadlines and
 * statuses can be controlled precisely.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@ActiveProfiles("test")
class AccountabilityIntegrationTest {

    private static final ParameterizedTypeReference<List<Complaint>> COMPLAINT_LIST =
            new ParameterizedTypeReference<>() {
            };

    @Autowired
    private TestRestTemplate rest;

    @Autowired
    private ComplaintRepository repository;

    @BeforeEach
    void cleanDatabase() {
        repository.deleteAll();
    }

    private Complaint seed(String description, Category category, String department, Status status,
                           Instant createdAt, Instant slaDeadline, Instant resolvedAt) {
        Complaint c = new Complaint();
        c.setDescription(description);
        c.setCategory(category);
        c.setDepartment(department);
        c.setStatus(status);
        c.setLatitude(30.35);
        c.setLongitude(76.36);
        c.setCreatedAt(createdAt);
        c.setSlaDeadline(slaDeadline);
        c.setResolvedAt(resolvedAt);
        return repository.save(c);
    }

    private List<Complaint> get(String url) {
        ResponseEntity<List<Complaint>> response = rest.exchange(url, HttpMethod.GET, null, COMPLAINT_LIST);
        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);
        return response.getBody();
    }

    @Test
    void listFiltersByStatusCategoryAndDepartment() {
        Instant now = Instant.now();
        Instant later = now.plus(Duration.ofDays(1));
        seed("pothole open", Category.POTHOLE, "Public Works Department", Status.RECEIVED, now, later, null);
        seed("pothole assigned", Category.POTHOLE, "Public Works Department", Status.ASSIGNED, now, later, null);
        seed("garbage open", Category.GARBAGE, "Sanitation Department", Status.RECEIVED, now, later, null);

        assertThat(get("/api/complaints")).hasSize(3);
        assertThat(get("/api/complaints?status=RECEIVED")).extracting(Complaint::getDescription)
                .containsExactlyInAnyOrder("pothole open", "garbage open");
        assertThat(get("/api/complaints?category=POTHOLE")).hasSize(2);
        assertThat(get("/api/complaints?department=Sanitation Department")).extracting(Complaint::getDescription)
                .containsExactly("garbage open");
        assertThat(get("/api/complaints?status=RECEIVED&category=POTHOLE")).extracting(Complaint::getDescription)
                .containsExactly("pothole open");
    }

    @Test
    void listIsSortedNewestFirst() {
        Instant now = Instant.now();
        seed("older", Category.POTHOLE, "d", Status.RECEIVED, now.minus(Duration.ofHours(2)), now.plus(Duration.ofDays(1)), null);
        seed("newer", Category.POTHOLE, "d", Status.RECEIVED, now, now.plus(Duration.ofDays(1)), null);

        assertThat(get("/api/complaints")).extracting(Complaint::getDescription).containsExactly("newer", "older");
    }

    @Test
    void unknownStatusFilterReturns400() {
        ResponseEntity<String> response = rest.getForEntity("/api/complaints?status=NOPE", String.class);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
    }

    @Test
    void overdueReturnsOnlyOpenComplaintsPastDeadlineMostOverdueFirst() {
        Instant now = Instant.now();
        Instant past = now.minus(Duration.ofHours(5));
        Instant morePast = now.minus(Duration.ofDays(2));
        Instant future = now.plus(Duration.ofDays(1));

        seed("overdue a little", Category.POTHOLE, "d", Status.IN_PROGRESS, past.minus(Duration.ofDays(3)), past, null);
        seed("overdue a lot", Category.GARBAGE, "d", Status.RECEIVED, morePast.minus(Duration.ofDays(3)), morePast, null);
        seed("still on time", Category.DRAINAGE, "d", Status.RECEIVED, now, future, null);
        seed("resolved late", Category.STREETLIGHT, "d", Status.RESOLVED, past.minus(Duration.ofDays(3)), past, now);

        assertThat(get("/api/complaints/overdue")).extracting(Complaint::getDescription)
                .containsExactly("overdue a lot", "overdue a little");
    }

    @Test
    void statsSummarisesStatusDepartmentOverdueAndSlaCompliance() {
        Instant now = Instant.now();
        Instant deadline = now.minus(Duration.ofDays(1));
        Instant created = now.minus(Duration.ofDays(4));

        seed("resolved on time", Category.POTHOLE, "Public Works Department", Status.RESOLVED,
                created, deadline, deadline.minus(Duration.ofHours(3)));
        seed("resolved late", Category.POTHOLE, "Public Works Department", Status.RESOLVED,
                created, deadline, deadline.plus(Duration.ofHours(3)));
        seed("open and overdue", Category.GARBAGE, "Sanitation Department", Status.IN_PROGRESS,
                created, deadline, null);
        seed("open on time", Category.WATER_LEAKAGE, "Water Supply Board", Status.RECEIVED,
                now, now.plus(Duration.ofDays(1)), null);

        ComplaintStats stats = rest.getForObject("/api/complaints/stats", ComplaintStats.class);

        assertThat(stats.total()).isEqualTo(4);
        assertThat(stats.byStatus()).containsEntry("RESOLVED", 2L).containsEntry("IN_PROGRESS", 1L)
                .containsEntry("RECEIVED", 1L).containsEntry("ASSIGNED", 0L);
        assertThat(stats.byCategory()).containsEntry("POTHOLE", 2L).containsEntry("DRAINAGE", 0L);
        assertThat(stats.byDepartment()).containsEntry("Public Works Department", 2L)
                .containsEntry("Sanitation Department", 1L);
        assertThat(stats.overdue()).isEqualTo(1);
        assertThat(stats.resolved()).isEqualTo(2);
        assertThat(stats.resolvedWithinSla()).isEqualTo(1);
        assertThat(stats.slaComplianceRate()).isEqualTo(0.5);
    }

    @Test
    void statsOnEmptyDatabaseHasNoComplianceRate() {
        ComplaintStats stats = rest.getForObject("/api/complaints/stats", ComplaintStats.class);

        assertThat(stats.total()).isZero();
        assertThat(stats.slaComplianceRate()).isNull();
        assertThat(stats.byStatus()).hasSize(Status.values().length);
    }
}

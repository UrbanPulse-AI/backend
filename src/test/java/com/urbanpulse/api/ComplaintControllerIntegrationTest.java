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
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.test.context.ActiveProfiles;

import java.time.Duration;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * End-to-end test of POST + GET /api/complaints against a live context
 * backed by in-memory H2 (test profile). No Postgres required.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@ActiveProfiles("test")
class ComplaintControllerIntegrationTest {

    @Autowired
    private TestRestTemplate rest;

    @Autowired
    private ComplaintRepository repository;

    /** Each test starts from an empty table so assertions don't depend on test order. */
    @BeforeEach
    void cleanDatabase() {
        repository.deleteAll();
    }

    @Test
    void postCreatesComplaintWithServerSetFields() {
        ComplaintRequest request = new ComplaintRequest();
        request.setDescription("Large pothole near the market crossing");
        request.setCategory(Category.POTHOLE);
        request.setLatitude(30.3540);
        request.setLongitude(76.3660);

        ResponseEntity<Complaint> response =
                rest.postForEntity("/api/complaints", request, Complaint.class);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.CREATED);
        Complaint saved = response.getBody();
        assertThat(saved).isNotNull();
        assertThat(saved.getId()).isNotNull();
        assertThat(saved.getDescription()).isEqualTo("Large pothole near the market crossing");
        assertThat(saved.getCategory()).isEqualTo(Category.POTHOLE);
        // Server-set fields:
        assertThat(saved.getStatus()).isEqualTo(Status.RECEIVED);
        assertThat(saved.getCreatedAt()).isNotNull();
        assertThat(saved.getDepartment()).isEqualTo("Public Works Department");
        // POTHOLE carries a 3-day SLA (see SlaPolicy):
        assertThat(saved.getSlaDeadline()).isEqualTo(saved.getCreatedAt().plus(Duration.ofDays(3)));
    }

    @Test
    void getReturnsSavedComplaints() {
        ComplaintRequest request = new ComplaintRequest();
        request.setDescription("Overflowing garbage bin on 3rd street");
        request.setCategory(Category.GARBAGE);
        request.setLatitude(30.3400);
        request.setLongitude(76.3800);
        rest.postForEntity("/api/complaints", request, Complaint.class);

        ResponseEntity<List<Complaint>> response = rest.exchange(
                "/api/complaints",
                HttpMethod.GET,
                null,
                new ParameterizedTypeReference<List<Complaint>>() {
                });

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(response.getBody()).isNotNull();
        assertThat(response.getBody())
                .anyMatch(c -> "Overflowing garbage bin on 3rd street".equals(c.getDescription())
                        && "Sanitation Department".equals(c.getDepartment()));
    }

    @Test
    void getByIdReturnsTheComplaint() {
        ComplaintRequest request = new ComplaintRequest();
        request.setDescription("Streetlight out on Mall Road");
        request.setCategory(Category.STREETLIGHT);
        request.setLatitude(30.3300);
        request.setLongitude(76.3900);
        Complaint created = rest.postForEntity("/api/complaints", request, Complaint.class).getBody();

        ResponseEntity<Complaint> response =
                rest.getForEntity("/api/complaints/" + created.getId(), Complaint.class);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(response.getBody()).isNotNull();
        assertThat(response.getBody().getId()).isEqualTo(created.getId());
        assertThat(response.getBody().getDescription()).isEqualTo("Streetlight out on Mall Road");
    }

    @Test
    void getByIdReturns404WhenMissing() {
        ResponseEntity<String> response =
                rest.getForEntity("/api/complaints/999999", String.class);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.NOT_FOUND);
    }

    @Test
    void patchStatusUpdatesTheComplaint() {
        ComplaintRequest request = new ComplaintRequest();
        request.setDescription("Drain blocked near school gate");
        request.setCategory(Category.DRAINAGE);
        request.setLatitude(30.3600);
        request.setLongitude(76.3700);
        Complaint created = rest.postForEntity("/api/complaints", request, Complaint.class).getBody();

        StatusUpdateRequest statusUpdate = new StatusUpdateRequest();
        statusUpdate.setStatus(Status.ASSIGNED);

        Complaint updated = rest.patchForObject(
                "/api/complaints/" + created.getId() + "/status", statusUpdate, Complaint.class);

        assertThat(updated).isNotNull();
        assertThat(updated.getStatus()).isEqualTo(Status.ASSIGNED);
    }

    @Test
    void patchStatusReturns404WhenMissing() {
        StatusUpdateRequest statusUpdate = new StatusUpdateRequest();
        statusUpdate.setStatus(Status.ASSIGNED);

        // patchForObject discards status codes on error, so exchange() is used here
        // via a PATCH-capable request factory already registered on `rest`.
        ResponseEntity<String> response = rest.exchange(
                "/api/complaints/999999/status",
                HttpMethod.PATCH,
                new org.springframework.http.HttpEntity<>(statusUpdate),
                String.class);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.NOT_FOUND);
    }

    @Test
    void clustersGroupNearbySameCategoryComplaintsOnly() {
        // Three potholes within ~50m of each other on the same street:
        createComplaint("Pothole outside gate 1", Category.POTHOLE, 30.35000, 76.36000);
        createComplaint("Pothole outside gate 1, other side", Category.POTHOLE, 30.35030, 76.36000);
        createComplaint("Same pothole, reported again", Category.POTHOLE, 30.35015, 76.36020);
        // A pothole ~1.1km away — different incident, should not join the cluster:
        createComplaint("Unrelated pothole across town", Category.POTHOLE, 30.36000, 76.36000);
        // Garbage at the exact same spot as the cluster — different category, should not merge:
        createComplaint("Garbage pile outside gate 1", Category.GARBAGE, 30.35000, 76.36000);

        ResponseEntity<List<ComplaintCluster>> response = rest.exchange(
                "/api/complaints/clusters?radiusMeters=100",
                HttpMethod.GET,
                null,
                new ParameterizedTypeReference<List<ComplaintCluster>>() {
                });

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);
        List<ComplaintCluster> clusters = response.getBody();
        assertThat(clusters).isNotNull();
        assertThat(clusters)
                .filteredOn(c -> c.getCategory() == Category.POTHOLE)
                .hasSize(1)
                .first()
                .satisfies(c -> assertThat(c.getCount()).isEqualTo(3));
        assertThat(clusters).noneMatch(c -> c.getCategory() == Category.GARBAGE);
    }

    @Test
    void statusMovesThroughFullLifecycleAndStampsResolvedAt() {
        Complaint c = createAndReturn("Leak at main valve", Category.WATER_LEAKAGE, 30.30, 76.30);
        assertThat(c.getResolvedAt()).isNull();

        assertThat(patchStatus(c.getId(), Status.ASSIGNED).getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(patchStatus(c.getId(), Status.IN_PROGRESS).getStatusCode()).isEqualTo(HttpStatus.OK);
        ResponseEntity<Complaint> resolved = patchStatusAs(c.getId(), Status.RESOLVED);

        assertThat(resolved.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(resolved.getBody().getStatus()).isEqualTo(Status.RESOLVED);
        assertThat(resolved.getBody().getResolvedAt()).isNotNull();
    }

    @Test
    void skippingAStatusStepReturns409() {
        Complaint c = createAndReturn("Pothole", Category.POTHOLE, 30.31, 76.31);

        ResponseEntity<String> response = patchStatus(c.getId(), Status.RESOLVED);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.CONFLICT);
        assertThat(response.getBody()).contains("RECEIVED").contains("RESOLVED");
        assertThat(rest.getForObject("/api/complaints/" + c.getId(), Complaint.class).getStatus())
                .isEqualTo(Status.RECEIVED);
    }

    @Test
    void reopeningAResolvedComplaintClearsResolvedAt() {
        Complaint c = createAndReturn("Streetlight", Category.STREETLIGHT, 30.32, 76.32);
        patchStatus(c.getId(), Status.ASSIGNED);
        patchStatus(c.getId(), Status.IN_PROGRESS);
        patchStatus(c.getId(), Status.RESOLVED);

        ResponseEntity<Complaint> reopened = patchStatusAs(c.getId(), Status.IN_PROGRESS);

        assertThat(reopened.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(reopened.getBody().getResolvedAt()).isNull();
    }

    @Test
    void patchWithSameStatusReturns409() {
        Complaint c = createAndReturn("Garbage", Category.GARBAGE, 30.33, 76.33);

        assertThat(patchStatus(c.getId(), Status.RECEIVED).getStatusCode()).isEqualTo(HttpStatus.CONFLICT);
    }

    private Complaint createAndReturn(String description, Category category, double lat, double lon) {
        ComplaintRequest request = new ComplaintRequest();
        request.setDescription(description);
        request.setCategory(category);
        request.setLatitude(lat);
        request.setLongitude(lon);
        return rest.postForEntity("/api/complaints", request, Complaint.class).getBody();
    }

    private ResponseEntity<String> patchStatus(Long id, Status status) {
        StatusUpdateRequest body = new StatusUpdateRequest();
        body.setStatus(status);
        return rest.exchange("/api/complaints/" + id + "/status", HttpMethod.PATCH,
                new HttpEntity<>(body), String.class);
    }

    private ResponseEntity<Complaint> patchStatusAs(Long id, Status status) {
        StatusUpdateRequest body = new StatusUpdateRequest();
        body.setStatus(status);
        return rest.exchange("/api/complaints/" + id + "/status", HttpMethod.PATCH,
                new HttpEntity<>(body), Complaint.class);
    }

    @Test
    void postWithMissingCategoryReturns400() {
        Map<String, Object> body = Map.of(
                "description", "No category given", "latitude", 30.35, "longitude", 76.36);

        ResponseEntity<String> response = rest.postForEntity("/api/complaints", body, String.class);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
        assertThat(response.getBody()).contains("category");
    }

    @Test
    void postWithBlankDescriptionReturns400() {
        Map<String, Object> body = Map.of(
                "description", "  ", "category", "POTHOLE", "latitude", 30.35, "longitude", 76.36);

        ResponseEntity<String> response = rest.postForEntity("/api/complaints", body, String.class);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
        assertThat(response.getBody()).contains("description");
    }

    @Test
    void postWithOutOfRangeCoordinatesReturns400() {
        Map<String, Object> body = Map.of(
                "description", "Bad coords", "category", "POTHOLE", "latitude", 123.0, "longitude", 76.36);

        ResponseEntity<String> response = rest.postForEntity("/api/complaints", body, String.class);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
        assertThat(response.getBody()).contains("latitude");
    }

    @Test
    void postWithUnknownCategoryReturns400() {
        Map<String, Object> body = Map.of(
                "description", "Alien", "category", "UFO_SIGHTING", "latitude", 30.35, "longitude", 76.36);

        ResponseEntity<String> response = rest.postForEntity("/api/complaints", body, String.class);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
    }

    private void createComplaint(String description, Category category, double lat, double lon) {
        ComplaintRequest request = new ComplaintRequest();
        request.setDescription(description);
        request.setCategory(category);
        request.setLatitude(lat);
        request.setLongitude(lon);
        rest.postForEntity("/api/complaints", request, Complaint.class);
    }
}

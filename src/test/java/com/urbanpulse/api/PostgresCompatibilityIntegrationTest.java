package com.urbanpulse.api;

import com.urbanpulse.model.Complaint;
import com.urbanpulse.model.Status;
import io.zonky.test.db.postgres.embedded.EmbeddedPostgres;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.client.TestRestTemplate;
import org.springframework.core.ParameterizedTypeReference;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

import java.io.IOException;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Runs the main flows against a REAL PostgreSQL (embedded binaries, no Docker)
 * instead of H2, using the production datasource settings. Catches SQL/DDL that
 * H2's PostgreSQL mode tolerates but Postgres rejects.
 *
 * The schema comes from the Flyway migrations, exactly as in production. This is
 * plain PostgreSQL without PostGIS, so it also proves the migrations skip PostGIS
 * cleanly and clustering falls back to the Java engine
 * (PostgisClusteringIntegrationTest covers the PostGIS path).
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class PostgresCompatibilityIntegrationTest {

    private static EmbeddedPostgres postgres;

    @DynamicPropertySource
    static void datasource(DynamicPropertyRegistry registry) throws IOException {
        postgres = EmbeddedPostgres.builder().start();
        registry.add("spring.datasource.url", () -> postgres.getJdbcUrl("postgres", "postgres"));
        registry.add("spring.datasource.username", () -> "postgres");
        registry.add("spring.datasource.password", () -> "");
    }

    @AfterAll
    static void stopPostgres() throws IOException {
        if (postgres != null) {
            postgres.close();
        }
    }

    @Autowired
    private TestRestTemplate rest;

    @Test
    void fullComplaintFlowWorksOnRealPostgres() {
        // Create: one with an explicit category, one inferred by the classifier.
        Complaint pothole = rest.postForEntity("/api/complaints", Map.of(
                "description", "Deep pothole near market", "category", "POTHOLE",
                "latitude", 30.3540, "longitude", 76.3660), Complaint.class).getBody();
        Complaint nearby = rest.postForEntity("/api/complaints", Map.of(
                "description", "Another large pothole, road is damaged with holes",
                "latitude", 30.3541, "longitude", 76.3661), Complaint.class).getBody();
        assertThat(pothole.getId()).isNotNull();
        assertThat(nearby.getCategory().name()).isEqualTo("POTHOLE");
        assertThat(nearby.getCategoryConfidence()).isNotNull();
        assertThat(nearby.getSlaDeadline()).isNotNull();

        // Read / filter (JPA Specification + ORDER BY) / by id.
        List<Complaint> filtered = rest.exchange("/api/complaints?status=RECEIVED&category=POTHOLE",
                HttpMethod.GET, null, new ParameterizedTypeReference<List<Complaint>>() {
                }).getBody();
        assertThat(filtered).extracting(Complaint::getId).containsExactly(nearby.getId(), pothole.getId());
        assertThat(rest.getForEntity("/api/complaints/" + pothole.getId(), Complaint.class).getStatusCode())
                .isEqualTo(HttpStatus.OK);

        // Lifecycle through to RESOLVED (writes resolvedAt).
        for (Status next : List.of(Status.ASSIGNED, Status.IN_PROGRESS, Status.RESOLVED)) {
            ResponseEntity<Complaint> r = rest.exchange("/api/complaints/" + pothole.getId() + "/status",
                    HttpMethod.PATCH, new HttpEntity<>(Map.of("status", next.name())), Complaint.class);
            assertThat(r.getStatusCode()).isEqualTo(HttpStatus.OK);
        }

        // Derived overdue query, stats aggregation, and duplicate clustering.
        assertThat(rest.exchange("/api/complaints/overdue", HttpMethod.GET, null,
                new ParameterizedTypeReference<List<Complaint>>() {
                }).getStatusCode()).isEqualTo(HttpStatus.OK);
        ComplaintStats stats = rest.getForObject("/api/complaints/stats", ComplaintStats.class);
        assertThat(stats.total()).isEqualTo(2);
        assertThat(stats.resolved()).isEqualTo(1);
        List<Map<String, Object>> clusters = rest.exchange("/api/complaints/clusters", HttpMethod.GET, null,
                new ParameterizedTypeReference<List<Map<String, Object>>>() {
                }).getBody();
        assertThat(clusters).hasSize(1);
        List<?> ids = (List<?>) clusters.get(0).get("complaintIds");
        assertThat(ids).extracting(id -> ((Number) id).longValue())
                .containsExactlyInAnyOrder(pothole.getId(), nearby.getId());
    }
}

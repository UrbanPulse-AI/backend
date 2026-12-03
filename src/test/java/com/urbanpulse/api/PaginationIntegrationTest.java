package com.urbanpulse.api;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.urbanpulse.model.Category;
import com.urbanpulse.model.Complaint;
import com.urbanpulse.model.Status;
import com.urbanpulse.repository.ComplaintRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.client.TestRestTemplate;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.test.context.ActiveProfiles;

import java.time.Duration;
import java.time.Instant;

import static org.assertj.core.api.Assertions.assertThat;

/** GET /api/complaints?page=&size= and the auth endpoints with login switched off. */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@ActiveProfiles("test")
class PaginationIntegrationTest {

    @Autowired
    private TestRestTemplate rest;

    @Autowired
    private ComplaintRepository repository;

    @Autowired
    private ObjectMapper mapper;

    @BeforeEach
    void seed() {
        repository.deleteAll();
        Instant base = Instant.now().minus(Duration.ofDays(1));
        for (int i = 0; i < 5; i++) {
            Complaint c = new Complaint();
            c.setDescription("Complaint " + i);
            c.setCategory(i % 2 == 0 ? Category.POTHOLE : Category.GARBAGE);
            c.setStatus(Status.RECEIVED);
            c.setLatitude(30.35);
            c.setLongitude(76.36);
            c.setCreatedAt(base.plusSeconds(i * 60L));
            repository.save(c);
        }
    }

    @Test
    void pagesAreNewestFirstWithTotals() throws Exception {
        JsonNode first = mapper.readTree(rest.getForObject("/api/complaints?page=0&size=2", String.class));
        JsonNode last = mapper.readTree(rest.getForObject("/api/complaints?page=2&size=2", String.class));

        assertThat(first.get("totalElements").asLong()).isEqualTo(5);
        assertThat(first.get("totalPages").asInt()).isEqualTo(3);
        assertThat(first.get("content").get(0).get("description").asText()).isEqualTo("Complaint 4");
        assertThat(first.get("content").get(1).get("description").asText()).isEqualTo("Complaint 3");
        assertThat(last.get("content")).hasSize(1);
        assertThat(last.get("content").get(0).get("description").asText()).isEqualTo("Complaint 0");
    }

    @Test
    void filtersApplyToPages() throws Exception {
        JsonNode page = mapper.readTree(rest.getForObject("/api/complaints?page=0&size=10&category=POTHOLE", String.class));

        assertThat(page.get("totalElements").asLong()).isEqualTo(3);
    }

    @Test
    void withoutPageTheListStaysAPlainArray() throws Exception {
        JsonNode list = mapper.readTree(rest.getForObject("/api/complaints", String.class));

        assertThat(list.isArray()).isTrue();
        assertThat(list).hasSize(5);
    }

    @Test
    void invalidPageOrSizeIs400() {
        assertThat(rest.getForEntity("/api/complaints?page=-1", String.class).getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
        assertThat(rest.getForEntity("/api/complaints?page=0&size=0", String.class).getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
        assertThat(rest.getForEntity("/api/complaints?page=0&size=101", String.class).getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
    }

    @Test
    void loginIsUnavailableWhenSecurityIsOff() throws Exception {
        JsonNode config = mapper.readTree(rest.getForObject("/api/auth/config", String.class));
        ResponseEntity<String> login = rest.postForEntity("/api/auth/login",
                java.util.Map.of("username", "citizen", "password", "citizen-demo"), String.class);

        assertThat(config.get("securityEnabled").asBoolean()).isFalse();
        assertThat(login.getStatusCode()).isEqualTo(HttpStatus.NOT_FOUND);
        assertThat(mapper.readTree(rest.getForObject("/api/complaints/mine", String.class))).isEmpty();
    }

    @Test
    void clusterRadiusMustBeSensible() {
        assertThat(rest.getForEntity("/api/complaints/clusters?radiusMeters=0", String.class).getStatusCode())
                .isEqualTo(HttpStatus.BAD_REQUEST);
        assertThat(rest.getForEntity("/api/complaints/clusters?radiusMeters=50000", String.class).getStatusCode())
                .isEqualTo(HttpStatus.BAD_REQUEST);
    }
}

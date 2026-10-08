package com.urbanpulse.api;

import com.urbanpulse.model.Complaint;
import com.urbanpulse.repository.ComplaintRepository;
import com.urbanpulse.service.Guidance;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.client.TestRestTemplate;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.test.context.ActiveProfiles;

import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

/** GET /api/complaints/{id}/guidance over real HTTP. */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@ActiveProfiles("test")
class GuidanceIntegrationTest {

    @Autowired
    private TestRestTemplate rest;

    @Autowired
    private ComplaintRepository repository;

    @BeforeEach
    void clean() {
        repository.deleteAll();
    }

    @Test
    void guidanceNamesTheRoutedDepartmentsOfficeWithScriptAndChecklist() {
        Complaint c = rest.postForEntity("/api/complaints", Map.of("description", "Big pothole near market",
                "category", "POTHOLE", "latitude", 30.354, "longitude", 76.366), Complaint.class).getBody();

        ResponseEntity<Guidance> response = rest.getForEntity("/api/complaints/" + c.getId() + "/guidance", Guidance.class);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);
        Guidance g = response.getBody();
        assertThat(g.trackingId()).isEqualTo(c.getId());
        assertThat(g.department()).isEqualTo("Public Works Department");
        assertThat(g.office().name()).contains("Public Works");
        assertThat(g.script()).contains(String.valueOf(c.getId())).contains("pothole");
        assertThat(g.checklist()).isNotEmpty();
        assertThat(g.sampleData()).isTrue();
    }

    @Test
    void guidanceForUnknownComplaintIs404() {
        ResponseEntity<String> response = rest.getForEntity("/api/complaints/999999/guidance", String.class);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.NOT_FOUND);
    }
}

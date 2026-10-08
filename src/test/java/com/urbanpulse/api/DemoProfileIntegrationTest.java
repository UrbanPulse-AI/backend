package com.urbanpulse.api;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.client.TestRestTemplate;
import org.springframework.core.ParameterizedTypeReference;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.test.context.ActiveProfiles;

import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * The "demo" profile must boot with no external database, load the sample
 * data, and serve the bundled UI at "/".
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@ActiveProfiles("demo")
class DemoProfileIntegrationTest {

    @Autowired
    private TestRestTemplate rest;

    @Test
    void demoProfileSeedsSampleDataWithOverdueResolvedAndDuplicates() {
        ComplaintStats stats = rest.getForObject("/api/complaints/stats", ComplaintStats.class);

        assertThat(stats.total()).isEqualTo(15);
        assertThat(stats.resolved()).isEqualTo(3);
        assertThat(stats.resolvedWithinSla()).isEqualTo(2);
        assertThat(stats.overdue()).isEqualTo(6);

        List<Map<String, Object>> clusters = rest.exchange("/api/complaints/clusters", HttpMethod.GET, null,
                new ParameterizedTypeReference<List<Map<String, Object>>>() {
                }).getBody();
        assertThat(clusters).hasSizeGreaterThanOrEqualTo(2);
    }

    @Test
    void seededComplaintsHaveAStatusTrailMatchingTheirStatus() {
        List<Map<String, Object>> all = rest.exchange("/api/complaints?status=RESOLVED", HttpMethod.GET, null,
                new ParameterizedTypeReference<List<Map<String, Object>>>() {
                }).getBody();
        assertThat(all).isNotEmpty();
        Number id = (Number) all.get(0).get("id");

        List<Map<String, Object>> rows = rest.exchange("/api/complaints/" + id + "/history", HttpMethod.GET, null,
                new ParameterizedTypeReference<List<Map<String, Object>>>() {
                }).getBody();

        assertThat(rows).extracting(r -> r.get("toStatus"))
                .containsExactly("RECEIVED", "ASSIGNED", "IN_PROGRESS", "RESOLVED");
    }

    @Test
    void uiIsServedAtRoot() {
        ResponseEntity<String> page = rest.getForEntity("/", String.class);

        assertThat(page.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(page.getBody()).contains("UrbanPulse AI").contains("app.js");
        assertThat(rest.getForEntity("/app.js", String.class).getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(rest.getForEntity("/style.css", String.class).getStatusCode()).isEqualTo(HttpStatus.OK);
    }
}

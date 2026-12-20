package com.urbanpulse.ratelimit;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.client.TestRestTemplate;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.boot.web.client.RestTemplateBuilder;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.test.context.ActiveProfiles;

import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

/** Low limits (2 per minute) with login on, so users and anonymous callers can both be checked. */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
        properties = {"spring.datasource.url=jdbc:h2:mem:ratelimit-test;DB_CLOSE_DELAY=-1;MODE=PostgreSQL",
                "urbanpulse.rate-limit.classify-per-minute=2",
                "urbanpulse.rate-limit.complaints-per-minute=2"})
@ActiveProfiles({"test", "secure"})
class RateLimitIntegrationTest {

    @LocalServerPort
    private int port;
    @Autowired
    private ObjectMapper mapper;

    private TestRestTemplate rest;

    /**
     * A plain JDK client: the default test client (Apache HttpClient 5) silently waits
     * out Retry-After and retries a 429, which would hide the response under test.
     */
    @org.junit.jupiter.api.BeforeEach
    void client() {
        rest = new TestRestTemplate(new RestTemplateBuilder()
                .requestFactory(SimpleClientHttpRequestFactory.class)
                .rootUri("http://localhost:" + port));
    }

    private ResponseEntity<String> post(String url, String user, String password, Object body) {
        HttpHeaders headers = new HttpHeaders();
        if (user != null) {
            headers.setBasicAuth(user, password);
        }
        return rest.exchange(url, HttpMethod.POST, new HttpEntity<>(body, headers), String.class);
    }

    @Test
    void classifyReturns429WithRetryAfterOverTheLimit() throws Exception {
        Map<String, String> body = Map.of("description", "Pothole on the main road");

        assertThat(post("/api/classify", "citizen", "citizen-demo", body).getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(post("/api/classify", "citizen", "citizen-demo", body).getStatusCode()).isEqualTo(HttpStatus.OK);
        ResponseEntity<String> third = post("/api/classify", "citizen", "citizen-demo", body);

        assertThat(third.getStatusCode()).isEqualTo(HttpStatus.TOO_MANY_REQUESTS);
        assertThat(Long.parseLong(third.getHeaders().getFirst(HttpHeaders.RETRY_AFTER))).isBetween(1L, 60L);
        JsonNode json = mapper.readTree(third.getBody());
        assertThat(json.get("status").asInt()).isEqualTo(429);
        assertThat(json.get("correlationId").asText()).isEqualTo(third.getHeaders().getFirst("X-Correlation-ID"));

        // Another user has their own bucket.
        assertThat(post("/api/classify", "auditor", "auditor-demo", body).getStatusCode()).isEqualTo(HttpStatus.OK);
    }

    @Test
    void anonymousFilingIsLimitedPerAddress() {
        Map<String, Object> body = Map.of("description", "Big pothole near the gate", "category", "POTHOLE",
                "latitude", 30.35, "longitude", 76.36);

        assertThat(post("/api/public/complaints", null, null, body).getStatusCode()).isEqualTo(HttpStatus.CREATED);
        assertThat(post("/api/public/complaints", null, null, body).getStatusCode()).isEqualTo(HttpStatus.CREATED);
        assertThat(post("/api/public/complaints", null, null, body).getStatusCode()).isEqualTo(HttpStatus.TOO_MANY_REQUESTS);

        // Reading is never limited.
        assertThat(rest.getForEntity("/api/public/complaints", String.class).getStatusCode()).isEqualTo(HttpStatus.OK);
    }
}

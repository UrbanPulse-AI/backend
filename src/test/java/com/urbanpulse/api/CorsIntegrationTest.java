package com.urbanpulse.api;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.client.TestRestTemplate;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.test.context.ActiveProfiles;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Verifies browser frontends on the allowed dev origins can call the API
 * (preflight succeeds) and that unknown origins are refused.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@ActiveProfiles("test")
class CorsIntegrationTest {

    @Autowired
    private TestRestTemplate rest;

    private ResponseEntity<String> preflight(String origin, String method) {
        HttpHeaders headers = new HttpHeaders();
        headers.set(HttpHeaders.ORIGIN, origin);
        headers.set(HttpHeaders.ACCESS_CONTROL_REQUEST_METHOD, method);
        headers.set(HttpHeaders.ACCESS_CONTROL_REQUEST_HEADERS, "content-type");
        return rest.exchange("/api/complaints", HttpMethod.OPTIONS, new HttpEntity<>(headers), String.class);
    }

    @Test
    void preflightFromAllowedOriginIsAccepted() {
        ResponseEntity<String> response = preflight("http://localhost:5173", "POST");

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(response.getHeaders().getAccessControlAllowOrigin()).isEqualTo("http://localhost:5173");
    }

    @Test
    void preflightFromUnknownOriginIsRejected() {
        ResponseEntity<String> response = preflight("http://evil.example.com", "POST");

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.FORBIDDEN);
        assertThat(response.getHeaders().getAccessControlAllowOrigin()).isNull();
    }
}

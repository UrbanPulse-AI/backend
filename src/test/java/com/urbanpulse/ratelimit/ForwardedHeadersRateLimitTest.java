package com.urbanpulse.ratelimit;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.client.TestRestTemplate;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.boot.web.client.RestTemplateBuilder;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.test.context.ActiveProfiles;

import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Behind a reverse proxy (FORWARD_HEADERS_STRATEGY=native): the test client connects
 * from 127.0.0.1, a trusted proxy address, so X-Forwarded-For names the real client
 * and each client gets its own bucket.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
        properties = {"spring.datasource.url=jdbc:h2:mem:forwarded-test;DB_CLOSE_DELAY=-1;MODE=PostgreSQL",
                "server.forward-headers-strategy=native",
                "urbanpulse.rate-limit.classify-per-minute=2"})
@ActiveProfiles("test")
class ForwardedHeadersRateLimitTest {

    @LocalServerPort
    private int port;
    private TestRestTemplate rest;

    @BeforeEach
    void client() {
        rest = new TestRestTemplate(new RestTemplateBuilder()
                .requestFactory(JdkClientHttpRequestFactory.class)
                .rootUri("http://localhost:" + port));
    }

    private ResponseEntity<String> classifyFrom(String clientIp) {
        HttpHeaders headers = new HttpHeaders();
        headers.set("X-Forwarded-For", clientIp);
        return rest.exchange("/api/classify", HttpMethod.POST,
                new HttpEntity<>(Map.of("description", "Garbage not collected"), headers), String.class);
    }

    @Test
    void eachRealClientBehindTheProxyHasItsOwnLimit() {
        assertThat(classifyFrom("198.51.100.7").getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(classifyFrom("198.51.100.7").getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(classifyFrom("198.51.100.7").getStatusCode()).isEqualTo(HttpStatus.TOO_MANY_REQUESTS);

        assertThat(classifyFrom("198.51.100.8").getStatusCode()).isEqualTo(HttpStatus.OK);
    }
}

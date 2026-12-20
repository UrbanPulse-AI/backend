package com.urbanpulse.cache;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.boot.test.web.client.TestRestTemplate;
import org.springframework.cache.CacheManager;
import org.springframework.data.redis.cache.RedisCacheManager;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

import java.io.IOException;
import java.net.ServerSocket;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

/** Redis configured but unreachable: every request still works, straight from the database. */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
        properties = {"spring.datasource.url=jdbc:h2:mem:redis-down-test;DB_CLOSE_DELAY=-1;MODE=PostgreSQL",
                "urbanpulse.cache.type=redis"})
@ActiveProfiles("test")
@ExtendWith(OutputCaptureExtension.class)
class RedisDownIntegrationTest {

    @DynamicPropertySource
    static void deadRedis(DynamicPropertyRegistry registry) throws IOException {
        int port;
        try (ServerSocket s = new ServerSocket(0)) {
            port = s.getLocalPort(); // free now, and nothing listens on it after the socket closes
        }
        int closedPort = port;
        registry.add("spring.data.redis.host", () -> "127.0.0.1");
        registry.add("spring.data.redis.port", () -> closedPort);
    }

    @Autowired
    private TestRestTemplate rest;
    @Autowired
    private CacheManager cacheManager;
    @Autowired
    private ObjectMapper mapper;

    @Test
    void requestsFallBackToTheDatabase(CapturedOutput output) throws Exception {
        assertThat(cacheManager).isInstanceOf(RedisCacheManager.class);

        long before = mapper.readTree(rest.getForObject("/api/complaints/stats", String.class)).get("total").asLong();

        // A write: its post-commit cache clear also fails, and must not fail the request.
        ResponseEntity<String> created = rest.postForEntity("/api/complaints",
                Map.of("description", "Pothole near the bus stand", "category", "POTHOLE",
                        "latitude", 30.35, "longitude", 76.36), String.class);
        assertThat(created.getStatusCode()).isEqualTo(HttpStatus.CREATED);

        ResponseEntity<String> stats = rest.getForEntity("/api/complaints/stats", String.class);
        assertThat(stats.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(mapper.readTree(stats.getBody()).get("total").asLong()).isEqualTo(before + 1);

        ResponseEntity<String> clusters = rest.getForEntity("/api/complaints/clusters?radiusMeters=100", String.class);
        assertThat(clusters.getStatusCode()).isEqualTo(HttpStatus.OK);

        assertThat(output.getOut()).contains("Cache unavailable");
    }
}

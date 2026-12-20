package com.urbanpulse.benchmark;

import org.junit.jupiter.api.Tag;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

/** Redis cache in Docker (Testcontainers); skipped without Docker. TTL raised to measure hits. */
@Tag("benchmark")
@Testcontainers(disabledWithoutDocker = true)
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
        properties = {"spring.datasource.url=jdbc:h2:mem:bench-redis;DB_CLOSE_DELAY=-1;MODE=PostgreSQL",
                "urbanpulse.cache.type=redis", "urbanpulse.cache.stats-ttl=10m"})
@ActiveProfiles("test")
class StatsRedisCacheBenchmark extends StatsBenchmarkBase {

    @Container
    static final GenericContainer<?> REDIS = new GenericContainer<>("redis:7-alpine").withExposedPorts(6379);

    @DynamicPropertySource
    static void redis(DynamicPropertyRegistry registry) {
        registry.add("spring.data.redis.host", REDIS::getHost);
        registry.add("spring.data.redis.port", () -> REDIS.getMappedPort(6379));
    }

    @Override
    String label() {
        return "Redis cache hit (Docker, same machine)";
    }
}

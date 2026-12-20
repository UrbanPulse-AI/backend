package com.urbanpulse.benchmark;

import org.junit.jupiter.api.Tag;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;

/**
 * Caffeine cache. The TTL is raised to 10 minutes so the run measures cache hits;
 * with the real 30 s TTL each scope also pays one miss (the no-cache time) every 30 s.
 */
@Tag("benchmark")
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
        properties = {"spring.datasource.url=jdbc:h2:mem:bench-memory;DB_CLOSE_DELAY=-1;MODE=PostgreSQL",
                "urbanpulse.cache.type=memory", "urbanpulse.cache.stats-ttl=10m"})
@ActiveProfiles("test")
class StatsMemoryCacheBenchmark extends StatsBenchmarkBase {

    @Override
    String label() {
        return "Caffeine (in-memory) cache hit";
    }
}

package com.urbanpulse.benchmark;

import org.junit.jupiter.api.Tag;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;

/** Cache off (TTL 0): every request reads all rows. Run: mvn -Pbenchmark test */
@Tag("benchmark")
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
        properties = {"spring.datasource.url=jdbc:h2:mem:bench-nocache;DB_CLOSE_DELAY=-1;MODE=PostgreSQL",
                "urbanpulse.cache.stats-ttl=0s"})
@ActiveProfiles("test")
class StatsNoCacheBenchmark extends StatsBenchmarkBase {

    @Override
    String label() {
        return "No cache";
    }
}

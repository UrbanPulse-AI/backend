package com.urbanpulse.cache;

import com.urbanpulse.api.ComplaintCluster;
import com.urbanpulse.api.ComplaintStats;
import com.urbanpulse.model.Category;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.cache.CacheManager;
import org.springframework.data.redis.cache.RedisCacheManager;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

/** Against a real Redis (Docker): values survive the JSON round trip and clearing works. Skipped without Docker. */
@Testcontainers(disabledWithoutDocker = true)
@SpringBootTest(properties = {"spring.datasource.url=jdbc:h2:mem:redis-test;DB_CLOSE_DELAY=-1;MODE=PostgreSQL",
        "urbanpulse.cache.type=redis"})
@ActiveProfiles("test")
class RedisCacheIntegrationTest {

    @Container
    static final GenericContainer<?> REDIS = new GenericContainer<>("redis:7-alpine").withExposedPorts(6379);

    @DynamicPropertySource
    static void redis(DynamicPropertyRegistry registry) {
        registry.add("spring.data.redis.host", REDIS::getHost);
        registry.add("spring.data.redis.port", () -> REDIS.getMappedPort(6379));
    }

    @Autowired
    private CacheManager cacheManager;
    @Autowired
    private SafeCache cache;

    @Test
    void valuesRoundTripThroughRedis() {
        assertThat(cacheManager).isInstanceOf(RedisCacheManager.class);

        ComplaintStats stats = new ComplaintStats(3, Map.of("RECEIVED", 3L), Map.of("POTHOLE", 3L),
                Map.of("Public Works Department", 3L), 1, 1, 0, 0, null);
        List<ComplaintCluster> clusters = List.of(new ComplaintCluster(Category.POTHOLE, 30.35, 76.36, List.of(1L, 2L)));

        cache.put(CacheNames.STATS, "dept:Public Works Department", stats);
        cache.put(CacheNames.CLUSTERS, "all|r=150", clusters);
        cache.put(CacheNames.LLM_CATEGORY, "abc", Category.DRAINAGE);

        assertThat((ComplaintStats) cache.getIfPresent(CacheNames.STATS, "dept:Public Works Department")).isEqualTo(stats);
        List<ComplaintCluster> back = cache.getIfPresent(CacheNames.CLUSTERS, "all|r=150");
        assertThat(back).hasSize(1);
        assertThat(back.get(0).getCategory()).isEqualTo(Category.POTHOLE);
        assertThat(back.get(0).getComplaintIds()).containsExactly(1L, 2L);
        assertThat((Category) cache.getIfPresent(CacheNames.LLM_CATEGORY, "abc")).isEqualTo(Category.DRAINAGE);
        assertThat((ComplaintStats) cache.getIfPresent(CacheNames.STATS, "dept:Sanitation Department")).isNull();

        cache.clear(CacheNames.STATS, CacheNames.CLUSTERS);

        assertThat((Object) cache.getIfPresent(CacheNames.STATS, "dept:Public Works Department")).isNull();
        assertThat((Object) cache.getIfPresent(CacheNames.CLUSTERS, "all|r=150")).isNull();
        assertThat((Category) cache.getIfPresent(CacheNames.LLM_CATEGORY, "abc")).isEqualTo(Category.DRAINAGE);
    }

    @Test
    void theDataVersionIsSharedThroughRedis() {
        // Two "instances": this app's version and a second client on the same Redis.
        DataVersion other = new RedisDataVersion(new org.springframework.data.redis.core.StringRedisTemplate(
                new org.springframework.data.redis.connection.lettuce.LettuceConnectionFactory(REDIS.getHost(),
                        REDIS.getMappedPort(6379)) {{
                    afterPropertiesSet();
                    start();
                }}));
        // Values are typed per cache in Redis; LLM_CATEGORY holds a Category, so it is used here.
        cache.getOrLoadVersioned(CacheNames.LLM_CATEGORY, "x", () -> Category.POTHOLE);
        assertThat((Category) cache.getOrLoadVersioned(CacheNames.LLM_CATEGORY, "x", () -> Category.GARBAGE))
                .isEqualTo(Category.POTHOLE);

        other.bump(); // a change committed on the other instance

        assertThat((Category) cache.getOrLoadVersioned(CacheNames.LLM_CATEGORY, "x", () -> Category.GARBAGE))
                .isEqualTo(Category.GARBAGE);
    }
}

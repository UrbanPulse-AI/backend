package com.urbanpulse.ratelimit;

import org.junit.jupiter.api.Test;
import org.springframework.data.redis.connection.lettuce.LettuceClientConfiguration;
import org.springframework.data.redis.connection.lettuce.LettuceConnectionFactory;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.connection.RedisStandaloneConfiguration;
import org.testcontainers.DockerClientFactory;
import org.testcontainers.containers.GenericContainer;

import java.time.Duration;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

class RedisRateLimiterTest {

    private static StringRedisTemplate redisAt(String host, int port) {
        LettuceConnectionFactory factory = new LettuceConnectionFactory(new RedisStandaloneConfiguration(host, port),
                LettuceClientConfiguration.builder().commandTimeout(Duration.ofMillis(300)).build());
        factory.afterPropertiesSet();
        factory.start();
        return new StringRedisTemplate(factory);
    }

    @Test
    void twoInstancesShareOneLimitThroughRedis() {
        assumeTrue(DockerClientFactory.instance().isDockerAvailable(), "needs Docker");
        try (GenericContainer<?> redis = new GenericContainer<>("redis:7-alpine").withExposedPorts(6379)) {
            redis.start();
            RateLimiter a = new RedisRateLimiter(redisAt(redis.getHost(), redis.getMappedPort(6379)), new LocalRateLimiter(System::nanoTime));
            RateLimiter b = new RedisRateLimiter(redisAt(redis.getHost(), redis.getMappedPort(6379)), new LocalRateLimiter(System::nanoTime));

            assertThat(a.tryAcquire("file|ip:1.2.3.4", 3)).isZero();
            assertThat(b.tryAcquire("file|ip:1.2.3.4", 3)).isZero();
            assertThat(a.tryAcquire("file|ip:1.2.3.4", 3)).isZero();
            // Per-instance buckets would still allow this one (b has used only 1 of its 3).
            long wait = b.tryAcquire("file|ip:1.2.3.4", 3);
            assertThat(wait).isBetween(1L, 20L);

            assertThat(b.tryAcquire("file|ip:5.6.7.8", 3)).isZero();
        }
    }

    @Test
    void whenRedisIsDownItStillLimitsPerInstance() {
        // Nothing listens on port 1: every Redis call fails fast.
        RateLimiter limiter = new RedisRateLimiter(redisAt("127.0.0.1", 1), new LocalRateLimiter(System::nanoTime));

        assertThat(limiter.tryAcquire("classify|ip:9.9.9.9", 2)).isZero();
        assertThat(limiter.tryAcquire("classify|ip:9.9.9.9", 2)).isZero();
        assertThat(limiter.tryAcquire("classify|ip:9.9.9.9", 2)).isPositive();
    }
}

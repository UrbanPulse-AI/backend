package com.urbanpulse.cache;

import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.JavaType;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.github.benmanes.caffeine.cache.Caffeine;
import com.urbanpulse.api.ComplaintCluster;
import com.urbanpulse.api.ComplaintStats;
import com.urbanpulse.model.Category;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.cache.CacheManager;
import org.springframework.cache.caffeine.CaffeineCacheManager;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.data.redis.cache.BatchStrategies;
import org.springframework.data.redis.cache.RedisCacheConfiguration;
import org.springframework.data.redis.cache.RedisCacheManager;
import org.springframework.data.redis.cache.RedisCacheWriter;
import org.springframework.data.redis.connection.RedisConnectionFactory;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.serializer.Jackson2JsonRedisSerializer;
import org.springframework.data.redis.serializer.RedisSerializationContext;

import java.time.Duration;
import java.util.List;
import java.util.Map;

/**
 * Builds the Spring {@link CacheManager}: Redis normally, Caffeine (in-memory) for
 * the demo and test profiles so they run without Docker.
 *
 * Redis values are JSON with one fixed type per cache (not Jackson "default
 * typing"), so nothing in Redis can make the app instantiate an arbitrary class.
 */
@Configuration
@EnableConfigurationProperties(UrbanPulseCacheProperties.class)
public class CacheConfig {

    private static final List<String> NAMES = List.of(CacheNames.STATS, CacheNames.CLUSTERS, CacheNames.LLM_CATEGORY);

    @Bean
    CacheManager cacheManager(UrbanPulseCacheProperties props, ObjectProvider<RedisConnectionFactory> redis,
                              ObjectMapper appMapper) {
        if (props.getType() == UrbanPulseCacheProperties.Type.MEMORY) {
            CaffeineCacheManager manager = new CaffeineCacheManager();
            manager.setAllowNullValues(false);
            for (String name : NAMES) {
                manager.registerCustomCache(name, Caffeine.newBuilder()
                        .expireAfterWrite(positive(props.ttlFor(name)))
                        .maximumSize(10_000)
                        .build());
            }
            return manager;
        }

        ObjectMapper mapper = appMapper.copy().configure(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES, false);
        Map<String, JavaType> types = Map.of(
                CacheNames.STATS, mapper.constructType(ComplaintStats.class),
                CacheNames.CLUSTERS, mapper.getTypeFactory().constructCollectionType(List.class, ComplaintCluster.class),
                CacheNames.LLM_CATEGORY, mapper.constructType(Category.class));

        RedisCacheManager.RedisCacheManagerBuilder builder = RedisCacheManager
                // SCAN (not KEYS) when a whole cache is cleared, so Redis is never blocked.
                .builder(RedisCacheWriter.nonLockingRedisCacheWriter(redis.getObject(), BatchStrategies.scan(100)))
                .disableCreateOnMissingCache();
        for (String name : NAMES) {
            builder.withCacheConfiguration(name, RedisCacheConfiguration.defaultCacheConfig()
                    .entryTtl(positive(props.ttlFor(name)))
                    .disableCachingNullValues()
                    .prefixCacheNameWith("urbanpulse:")
                    .serializeValuesWith(RedisSerializationContext.SerializationPair.fromSerializer(
                            new Jackson2JsonRedisSerializer<>(mapper, types.get(name)))));
        }
        return builder.build();
    }

    /** Shared in Redis when the cache is in Redis, so all instances agree on it. */
    @Bean
    DataVersion complaintDataVersion(UrbanPulseCacheProperties props, ObjectProvider<RedisConnectionFactory> redis) {
        if (props.getType() == UrbanPulseCacheProperties.Type.MEMORY) {
            return new MemoryDataVersion();
        }
        return new RedisDataVersion(new StringRedisTemplate(redis.getObject()));
    }

    /** A zero TTL means "off" and is handled by {@link SafeCache}; the store itself still needs a positive one. */
    private static Duration positive(Duration ttl) {
        return ttl.isZero() || ttl.isNegative() ? Duration.ofSeconds(1) : ttl;
    }
}

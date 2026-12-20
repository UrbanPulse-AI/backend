package com.urbanpulse.cache;

import org.springframework.boot.context.properties.ConfigurationProperties;

import java.time.Duration;

/**
 * {@code urbanpulse.cache.*}: which cache store to use and how long entries live.
 * A TTL of zero turns that cache off (every call goes to the database).
 */
@ConfigurationProperties(prefix = "urbanpulse.cache")
public class UrbanPulseCacheProperties {

    public enum Type { REDIS, MEMORY }

    /** REDIS (shared across instances) or MEMORY (Caffeine, per instance; demo and tests). */
    private Type type = Type.REDIS;
    /** Short, because overdue counts change as time passes even when no complaint changes. */
    private Duration statsTtl = Duration.ofSeconds(30);
    private Duration clustersTtl = Duration.ofSeconds(30);
    /** The same text always gets the same answer from the same model, so this can be long. */
    private Duration llmTtl = Duration.ofHours(24);

    public Type getType() {
        return type;
    }

    public void setType(Type type) {
        this.type = type;
    }

    public Duration getStatsTtl() {
        return statsTtl;
    }

    public void setStatsTtl(Duration statsTtl) {
        this.statsTtl = statsTtl;
    }

    public Duration getClustersTtl() {
        return clustersTtl;
    }

    public void setClustersTtl(Duration clustersTtl) {
        this.clustersTtl = clustersTtl;
    }

    public Duration getLlmTtl() {
        return llmTtl;
    }

    public void setLlmTtl(Duration llmTtl) {
        this.llmTtl = llmTtl;
    }

    public Duration ttlFor(String cacheName) {
        return switch (cacheName) {
            case CacheNames.STATS -> statsTtl;
            case CacheNames.CLUSTERS -> clustersTtl;
            case CacheNames.LLM_CATEGORY -> llmTtl;
            default -> throw new IllegalArgumentException("Unknown cache " + cacheName);
        };
    }
}

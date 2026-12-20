package com.urbanpulse.cache;

/** The caches the app uses. Each has its own TTL in {@link UrbanPulseCacheProperties}. */
public final class CacheNames {

    /** Dashboard numbers, keyed by the caller's visibility scope. */
    public static final String STATS = "stats";
    /** Duplicate clusters, keyed by visibility scope and radius. */
    public static final String CLUSTERS = "clusters";
    /** LLM category answers, keyed by a hash of the normalised text and the model name. */
    public static final String LLM_CATEGORY = "llmCategory";

    private CacheNames() {
    }
}

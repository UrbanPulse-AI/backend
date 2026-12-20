package com.urbanpulse.cache;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.cache.Cache;
import org.springframework.cache.CacheManager;
import org.springframework.stereotype.Component;

import java.time.Duration;
import java.time.Instant;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Supplier;

/**
 * Read-through caching that never fails a request.
 *
 * If the cache store (Redis) throws, the value is computed from the database as
 * if the cache did not exist, and a warning is logged (at most once a minute, so
 * an outage does not flood the log). A cache with a zero TTL is skipped.
 */
@Component
public class SafeCache {

    private static final Logger log = LoggerFactory.getLogger(SafeCache.class);
    private static final Duration WARN_EVERY = Duration.ofMinutes(1);

    private final CacheManager caches;
    private final UrbanPulseCacheProperties props;
    private final DataVersion version;
    private final AtomicReference<Instant> lastWarning = new AtomicReference<>(Instant.EPOCH);

    @org.springframework.beans.factory.annotation.Autowired
    public SafeCache(CacheManager caches, UrbanPulseCacheProperties props, DataVersion version) {
        this.caches = caches;
        this.props = props;
        this.version = version;
    }

    /** For caches that are not versioned (the LLM answers). */
    public SafeCache(CacheManager caches, UrbanPulseCacheProperties props) {
        this(caches, props, new MemoryDataVersion());
    }

    /** {@code key} as stored at data version {@code v}. */
    public static String versioned(long v, String key) {
        return "v" + v + "|" + key;
    }

    /**
     * Like {@link #getOrLoad}, for values computed from complaint data: the key
     * includes the current {@link DataVersion}. The version is read BEFORE loading,
     * so a value computed from rows that changed meanwhile is filed under the old
     * version and never served.
     */
    public <T> T getOrLoadVersioned(String cacheName, String key, Supplier<T> loader) {
        if (props.ttlFor(cacheName).isZero()) {
            return loader.get();
        }
        long v;
        try {
            v = version.current();
        } catch (RuntimeException e) {
            warn("read the data version for", cacheName, e);
            return loader.get();
        }
        return getOrLoad(cacheName, versioned(v, key), loader);
    }

    /**
     * Makes every versioned entry stale (call after a change commits). If the
     * store is down, entries already cached live until their TTL.
     */
    public void bumpVersion() {
        try {
            version.bump();
        } catch (RuntimeException e) {
            warn("bump the data version of", "complaints", e);
        }
    }

    /** The cached value for {@code key}, or {@code loader}'s result (which is then cached). */
    @SuppressWarnings("unchecked")
    public <T> T getOrLoad(String cacheName, String key, Supplier<T> loader) {
        if (props.ttlFor(cacheName).isZero()) {
            return loader.get();
        }
        Cache cache = caches.getCache(cacheName);
        try {
            Cache.ValueWrapper hit = cache.get(key);
            if (hit != null) {
                return (T) hit.get();
            }
        } catch (RuntimeException e) {
            warn("read from", cacheName, e);
            return loader.get();
        }
        T value = loader.get();
        put(cacheName, key, value);
        return value;
    }

    /** The cached value, or null on a miss or when the store is down. */
    @SuppressWarnings("unchecked")
    public <T> T getIfPresent(String cacheName, String key) {
        if (props.ttlFor(cacheName).isZero()) {
            return null;
        }
        try {
            Cache.ValueWrapper hit = caches.getCache(cacheName).get(key);
            return hit == null ? null : (T) hit.get();
        } catch (RuntimeException e) {
            warn("read from", cacheName, e);
            return null;
        }
    }

    public void put(String cacheName, String key, Object value) {
        if (value == null || props.ttlFor(cacheName).isZero()) {
            return;
        }
        try {
            caches.getCache(cacheName).put(key, value);
        } catch (RuntimeException e) {
            warn("write to", cacheName, e);
        }
    }

    /** Drops every entry of the given caches. */
    public void clear(String... cacheNames) {
        for (String name : cacheNames) {
            try {
                caches.getCache(name).clear();
            } catch (RuntimeException e) {
                // Entries we could not delete expire on their own within the TTL.
                warn("clear", name, e);
            }
        }
    }

    private void warn(String action, String cacheName, RuntimeException e) {
        Instant now = Instant.now();
        Instant last = lastWarning.get();
        if (now.isAfter(last.plus(WARN_EVERY)) && lastWarning.compareAndSet(last, now)) {
            log.warn("Cache unavailable: could not {} '{}', using the database instead ({})",
                    action, cacheName, e.toString());
        } else {
            log.debug("Cache unavailable: could not {} '{}'", action, cacheName, e);
        }
    }
}

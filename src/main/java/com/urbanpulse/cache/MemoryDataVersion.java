package com.urbanpulse.cache;

import java.util.concurrent.atomic.AtomicLong;

/** In-process version, for the in-memory cache (tests, demo, a single instance). */
public class MemoryDataVersion implements DataVersion {

    private final AtomicLong version = new AtomicLong();

    @Override
    public long current() {
        return version.get();
    }

    @Override
    public void bump() {
        version.incrementAndGet();
    }
}

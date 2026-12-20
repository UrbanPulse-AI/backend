package com.urbanpulse.cache;

/** Some complaint was created or changed; cached aggregates over complaints are now stale. */
public record ComplaintsChangedEvent() {
}

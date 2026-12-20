package com.urbanpulse.cache;

import org.springframework.stereotype.Component;
import org.springframework.transaction.event.TransactionPhase;
import org.springframework.transaction.event.TransactionalEventListener;

/**
 * Clears the complaint aggregates only AFTER the transaction commits. Clearing
 * before the commit would let another request reload the old rows and cache them
 * again; clearing on rollback would be pointless. With no transaction running
 * (a single auto-committed statement), it clears straight away.
 *
 * Whole caches are cleared rather than single keys: one change in department D
 * affects the "all departments" entry, D's entry and every cluster radius, and
 * the caches hold only a handful of keys with a 30 s TTL.
 */
@Component
public class ComplaintCacheInvalidator {

    private final SafeCache cache;

    public ComplaintCacheInvalidator(SafeCache cache) {
        this.cache = cache;
    }

    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT, fallbackExecution = true)
    public void onComplaintsChanged(ComplaintsChangedEvent event) {
        cache.clear(CacheNames.STATS, CacheNames.CLUSTERS);
    }
}

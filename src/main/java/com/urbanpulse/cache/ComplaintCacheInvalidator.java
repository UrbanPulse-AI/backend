package com.urbanpulse.cache;

import org.springframework.stereotype.Component;
import org.springframework.transaction.event.TransactionPhase;
import org.springframework.transaction.event.TransactionalEventListener;

/**
 * Makes the complaint aggregates stale only AFTER the transaction commits, by
 * bumping the {@link DataVersion} in their keys. Doing it before the commit would
 * let another request reload the old rows and cache them again; doing it on
 * rollback would be pointless. With no transaction running (a single
 * auto-committed statement), it happens straight away.
 *
 * One bump covers everything: a change in department D affects the "all
 * departments" entry, D's entry and every cluster radius. The old entries are
 * not deleted; nobody reads them any more and they expire within the TTL.
 */
@Component
public class ComplaintCacheInvalidator {

    private final SafeCache cache;

    public ComplaintCacheInvalidator(SafeCache cache) {
        this.cache = cache;
    }

    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT, fallbackExecution = true)
    public void onComplaintsChanged(ComplaintsChangedEvent event) {
        cache.bumpVersion();
    }
}

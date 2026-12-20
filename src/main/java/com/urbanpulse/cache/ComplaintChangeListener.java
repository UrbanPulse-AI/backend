package com.urbanpulse.cache;

import jakarta.persistence.PostPersist;
import jakarta.persistence.PostRemove;
import jakarta.persistence.PostUpdate;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Component;

/**
 * JPA entity listener on {@code Complaint}: every insert, update or delete made
 * through JPA announces a {@link ComplaintsChangedEvent}. Hooking the entity
 * (rather than each service method) means a new write path cannot forget to
 * invalidate. Bulk JPQL updates skip entity listeners, so the escalation claim
 * announces the change itself.
 */
@Component
public class ComplaintChangeListener {

    private final ApplicationEventPublisher events;

    public ComplaintChangeListener(ApplicationEventPublisher events) {
        this.events = events;
    }

    @PostPersist
    @PostUpdate
    @PostRemove
    void changed(Object complaint) {
        events.publishEvent(new ComplaintsChangedEvent());
    }
}

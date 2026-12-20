package com.urbanpulse.events;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.urbanpulse.model.Complaint;
import com.urbanpulse.tracing.CorrelationId;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;

/**
 * Records a complaint event in the outbox table. Must be called INSIDE the
 * transaction that makes the change: then the change and its event commit or roll
 * back together, and no event is ever lost or sent for a change that did not happen.
 *
 * The payload carries no description, ticket id, location or user name: only what
 * downstream consumers (analytics, notifications) need to look the complaint up.
 * Does nothing when event streaming is off, so the table stays empty.
 */
@Component
public class ComplaintOutbox {

    public static final String CREATED = "CREATED";
    public static final String STATUS_CHANGED = "STATUS_CHANGED";
    public static final String ESCALATED = "ESCALATED";

    private final OutboxEventRepository repository;
    private final EventStreamingProperties props;
    private final ObjectMapper mapper;

    public ComplaintOutbox(OutboxEventRepository repository, EventStreamingProperties props, ObjectMapper mapper) {
        this.repository = repository;
        this.props = props;
        this.mapper = mapper;
    }

    public void record(String type, Complaint c) {
        if (!props.isEnabled()) {
            return;
        }
        if (!TransactionSynchronizationManager.isActualTransactionActive()) {
            throw new IllegalStateException("Outbox events must be written inside the change's transaction");
        }
        String eventId = UUID.randomUUID().toString();
        Instant now = Instant.now();
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("eventId", eventId);
        payload.put("type", type);
        payload.put("occurredAt", now.toString());
        payload.put("complaintId", c.getId());
        payload.put("category", c.getCategory());
        payload.put("department", c.getDepartment());
        payload.put("status", c.getStatus());
        payload.put("escalationLevel", c.getEscalationLevel());
        payload.put("slaDeadline", c.getSlaDeadline() == null ? null : c.getSlaDeadline().toString());
        try {
            repository.save(new OutboxEvent(eventId, c.getId(), type, mapper.writeValueAsString(payload),
                    CorrelationId.current(), now));
        } catch (JsonProcessingException e) {
            throw new IllegalStateException("Could not serialise the event", e);
        }
    }
}

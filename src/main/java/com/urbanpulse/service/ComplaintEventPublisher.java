package com.urbanpulse.service;

import com.urbanpulse.api.WebSocketConfig;
import com.urbanpulse.model.Complaint;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.messaging.simp.SimpMessagingTemplate;
import org.springframework.stereotype.Component;

/**
 * Broadcasts complaint changes to WebSocket subscribers: the city-wide topic and
 * the owning department's topic. A failed broadcast is
 * logged and swallowed: the complaint is already saved, and a flaky dashboard
 * connection must never fail the citizen's request.
 */
@Component
public class ComplaintEventPublisher {

    private static final Logger log = LoggerFactory.getLogger(ComplaintEventPublisher.class);

    private final SimpMessagingTemplate messaging;

    public ComplaintEventPublisher(SimpMessagingTemplate messaging) {
        this.messaging = messaging;
    }

    public void created(Complaint complaint) {
        publish(new ComplaintEvent(ComplaintEvent.CREATED, complaint));
    }

    public void statusChanged(Complaint complaint) {
        publish(new ComplaintEvent(ComplaintEvent.STATUS_CHANGED, complaint));
    }

    public void escalated(Complaint complaint) {
        publish(new ComplaintEvent(ComplaintEvent.ESCALATED, complaint));
    }

    private void publish(ComplaintEvent event) {
        try {
            messaging.convertAndSend(WebSocketConfig.COMPLAINTS_TOPIC, event);
            String department = event.complaint().getDepartment();
            if (department != null && !department.isBlank()) {
                messaging.convertAndSend(WebSocketConfig.departmentTopic(department), event);
            }
        } catch (RuntimeException e) {
            log.warn("Could not broadcast {} for complaint {}", event.type(), event.complaint().getId(), e);
        }
    }
}

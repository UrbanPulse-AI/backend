package com.urbanpulse.service;

import com.urbanpulse.model.Complaint;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Tells someone outside the dashboard that a complaint was escalated.
 *
 * Always logs. When {@code urbanpulse.notify.webhook-url} is set, also POSTs a
 * JSON summary there, which is how an SMS/WhatsApp gateway, e-mail relay or chat
 * webhook is plugged in. A failed notification is logged and never undoes the
 * escalation.
 */
@Component
public class EscalationNotifier {

    private static final Logger log = LoggerFactory.getLogger(EscalationNotifier.class);

    private final String webhookUrl;
    private final RestClient http;

    public EscalationNotifier(@Value("${urbanpulse.notify.webhook-url:}") String webhookUrl,
                              RestClient.Builder http) {
        this.webhookUrl = webhookUrl == null ? "" : webhookUrl.trim();
        this.http = http.build();
    }

    public void escalated(Complaint c) {
        log.info("ESCALATED complaint #{} ({}) to {}; SLA deadline was {}",
                c.getId(), c.getCategory(), c.getEscalatedTo(), c.getSlaDeadline());
        if (webhookUrl.isEmpty()) {
            return;
        }
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("event", "ESCALATED");
        body.put("complaintId", c.getId());
        body.put("category", c.getCategory());
        body.put("department", c.getDepartment());
        body.put("escalatedTo", c.getEscalatedTo());
        body.put("slaDeadline", String.valueOf(c.getSlaDeadline()));
        body.put("escalatedAt", String.valueOf(c.getEscalatedAt()));
        body.put("text", "UrbanPulse: complaint #" + c.getId() + " (" + c.getCategory() + ") missed its SLA and was escalated to "
                + c.getEscalatedTo() + ".");
        try {
            http.post().uri(webhookUrl).contentType(MediaType.APPLICATION_JSON).body(body).retrieve().toBodilessEntity();
        } catch (RuntimeException e) {
            log.warn("Escalation webhook failed for complaint #{}", c.getId(), e);
        }
    }
}

package com.urbanpulse.service;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.EnableScheduling;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * Runs {@link EscalationService} on a fixed delay. Controlled by:
 * {@code urbanpulse.sla.escalation.enabled} (default true) and
 * {@code urbanpulse.sla.escalation.interval-ms} (default 60000; also the first delay).
 */
@Component
@EnableScheduling
@ConditionalOnProperty(name = "urbanpulse.sla.escalation.enabled", havingValue = "true", matchIfMissing = true)
public class EscalationScheduler {

    private static final Logger log = LoggerFactory.getLogger(EscalationScheduler.class);

    private final EscalationService escalation;

    public EscalationScheduler(EscalationService escalation) {
        this.escalation = escalation;
    }

    @Scheduled(fixedDelayString = "${urbanpulse.sla.escalation.interval-ms:60000}",
            initialDelayString = "${urbanpulse.sla.escalation.interval-ms:60000}")
    public void run() {
        try {
            int n = escalation.escalateOverdue().size();
            if (n > 0) {
                log.info("SLA escalation: escalated {} overdue complaint(s)", n);
            }
        } catch (RuntimeException e) {
            // A failed run must not kill the schedule; the next tick retries.
            log.warn("SLA escalation run failed", e);
        }
    }
}

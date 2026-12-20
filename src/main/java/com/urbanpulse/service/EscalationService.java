package com.urbanpulse.service;

import com.urbanpulse.cache.ComplaintsChangedEvent;
import com.urbanpulse.model.Complaint;
import com.urbanpulse.model.Status;
import com.urbanpulse.repository.ComplaintRepository;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;
import com.urbanpulse.events.ComplaintOutbox;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;

/**
 * SLA escalation along the {@link EscalationLadder}: flags open complaints that
 * have passed their deadline, announces each one on the live feed and sends a
 * notification.
 *
 * A scheduler (or the manual endpoint) asks the database for overdue complaints.
 * Each one is claimed with a conditional UPDATE ({@code ... where escalated_at is
 * null} for the first step, {@code ... where escalation_level = 1} for the
 * second), so several backend instances can run the job at once and every step is
 * still taken, broadcast and notified exactly once. Each claim and its outbox
 * event (for Kafka) commit in one transaction.
 */
@Service
public class EscalationService {

    private final ComplaintRepository repository;
    private final ComplaintEventPublisher events;
    private final EscalationNotifier notifier;
    private final SlaPolicy sla;
    private final ApplicationEventPublisher appEvents;
    private final TransactionTemplate tx;
    private final ComplaintOutbox outbox;

    public EscalationService(ComplaintRepository repository, ComplaintEventPublisher events,
                             EscalationNotifier notifier, SlaPolicy sla, ApplicationEventPublisher appEvents,
                             TransactionTemplate tx, ComplaintOutbox outbox) {
        this.repository = repository;
        this.events = events;
        this.notifier = notifier;
        this.sla = sla;
        this.appEvents = appEvents;
        this.tx = tx;
        this.outbox = outbox;
    }

    /** Runs a claim; if it wins, updates {@code c} and records the outbox event in the same transaction. */
    private boolean claim(Complaint c, java.util.function.IntSupplier update, Instant at, String to, int level) {
        Boolean won = tx.execute(s -> {
            if (update.getAsInt() != 1) {
                return false;
            }
            c.setEscalatedAt(at);
            c.setEscalatedTo(to);
            c.setEscalationLevel(level);
            outbox.record(ComplaintOutbox.ESCALATED, c);
            return true;
        });
        return Boolean.TRUE.equals(won);
    }

    /** Escalate everything overdue as of now. Safe to call repeatedly: each step happens once. */
    public List<Complaint> escalateOverdue() {
        return escalateOverdue(Instant.now());
    }

    List<Complaint> escalateOverdue(Instant now) {
        List<Complaint> escalated = new ArrayList<>();

        // Level 0 -> 1: past the SLA deadline and never escalated.
        for (Complaint c : repository.findBySlaDeadlineBeforeAndStatusNotAndEscalatedAtIsNull(now, Status.RESOLVED)) {
            String to = EscalationLadder.holder(1, c.getDepartment());
            if (claim(c, () -> repository.markEscalated(c.getId(), now, to), now, to, 1)) {
                escalated.add(c);
            }
        }

        // Level 1 -> 2: the Supervisor had one more full SLA window and it is still open.
        for (Complaint c : repository.findByEscalationLevelAndStatusNotAndSlaDeadlineBefore(1, Status.RESOLVED, now)) {
            if (c.getEscalatedAt() == null
                    || !c.getEscalatedAt().plus(sla.turnaroundFor(c.getCategory())).isBefore(now)) {
                continue;
            }
            String to = EscalationLadder.holder(2, c.getDepartment());
            if (claim(c, () -> repository.raiseEscalation(c.getId(), 1, 2, now, to), now, to, 2)) {
                escalated.add(c);
            }
        }

        if (!escalated.isEmpty()) {
            // The claims are bulk UPDATEs (already committed), which JPA entity listeners do not see.
            appEvents.publishEvent(new ComplaintsChangedEvent());
        }
        for (Complaint c : escalated) {
            events.escalated(c);
            notifier.escalated(c);
        }
        return escalated;
    }
}

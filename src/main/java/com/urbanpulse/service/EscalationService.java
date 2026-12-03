package com.urbanpulse.service;

import com.urbanpulse.model.Complaint;
import com.urbanpulse.model.Status;
import com.urbanpulse.repository.ComplaintRepository;
import org.springframework.stereotype.Service;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;

/**
 * SLA escalation: flags open complaints that have passed their deadline,
 * announces each one on the live feed and sends a notification.
 *
 * A scheduler (or the manual endpoint) asks the database for overdue,
 * not-yet-escalated complaints. Each one is claimed with a conditional UPDATE
 * ({@code ... where escalated_at is null}), so several backend instances can run
 * the job at once and every complaint is still escalated, broadcast and notified
 * exactly once. (The report's original design used Kafka for this; polling with
 * an atomic claim gives the same guarantee without running a broker.)
 */
@Service
public class EscalationService {

    private final ComplaintRepository repository;
    private final ComplaintEventPublisher events;
    private final EscalationNotifier notifier;

    public EscalationService(ComplaintRepository repository, ComplaintEventPublisher events,
                             EscalationNotifier notifier) {
        this.repository = repository;
        this.events = events;
        this.notifier = notifier;
    }

    /** Escalate everything overdue as of now. Safe to call repeatedly: each complaint is escalated once. */
    public List<Complaint> escalateOverdue() {
        return escalateOverdue(Instant.now());
    }

    List<Complaint> escalateOverdue(Instant now) {
        List<Complaint> due = repository.findBySlaDeadlineBeforeAndStatusNotAndEscalatedAtIsNull(now, Status.RESOLVED);
        List<Complaint> escalated = new ArrayList<>();
        for (Complaint c : due) {
            String to = c.getDepartment() == null ? "Supervisor" : "Supervisor, " + c.getDepartment();
            if (repository.markEscalated(c.getId(), now, to) == 1) {
                c.setEscalatedAt(now);
                c.setEscalatedTo(to);
                escalated.add(c);
            }
        }
        for (Complaint c : escalated) {
            events.escalated(c);
            notifier.escalated(c);
        }
        return escalated;
    }
}

package com.urbanpulse.service;

import com.urbanpulse.model.Complaint;
import com.urbanpulse.model.Status;
import com.urbanpulse.repository.ComplaintRepository;
import org.springframework.stereotype.Service;

import java.time.Instant;
import java.util.List;

/**
 * SLA escalation: flags open complaints that have passed their deadline and
 * announces each one on the live feed.
 *
 * WORK IN PROGRESS: this is a polling version. A scheduler (or the manual
 * endpoint) asks the database for overdue, not-yet-escalated complaints and
 * escalates them once. The design in the report puts this behind Kafka
 * events; that is not built. It also assumes a single backend instance:
 * two instances running at once could escalate the same complaint twice.
 * "Escalation" currently means recording who it goes to, not notifying anyone.
 */
@Service
public class EscalationService {

    private final ComplaintRepository repository;
    private final ComplaintEventPublisher events;

    public EscalationService(ComplaintRepository repository, ComplaintEventPublisher events) {
        this.repository = repository;
        this.events = events;
    }

    /** Escalate everything overdue as of now. Safe to call repeatedly: each complaint is escalated once. */
    public List<Complaint> escalateOverdue() {
        return escalateOverdue(Instant.now());
    }

    List<Complaint> escalateOverdue(Instant now) {
        List<Complaint> due = repository.findBySlaDeadlineBeforeAndStatusNotAndEscalatedAtIsNull(now, Status.RESOLVED);
        for (Complaint c : due) {
            c.setEscalatedAt(now);
            c.setEscalatedTo(c.getDepartment() == null ? "Supervisor" : "Supervisor, " + c.getDepartment());
        }
        List<Complaint> saved = repository.saveAll(due);
        saved.forEach(events::escalated);
        return saved;
    }
}

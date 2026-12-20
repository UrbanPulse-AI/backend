package com.urbanpulse.service;

import com.urbanpulse.api.ComplaintRequest;
import com.urbanpulse.api.FeedbackRequest;
import com.urbanpulse.model.Complaint;
import com.urbanpulse.model.ComplaintFeedback;
import com.urbanpulse.model.ComplaintImage;
import com.urbanpulse.model.ImageKind;
import com.urbanpulse.model.Status;
import com.urbanpulse.model.StatusHistoryEntry;
import com.urbanpulse.model.TicketIds;
import com.urbanpulse.repository.ComplaintFeedbackRepository;
import com.urbanpulse.repository.ComplaintImageRepository;
import com.urbanpulse.repository.ComplaintRepository;
import com.urbanpulse.repository.StatusHistoryRepository;
import com.urbanpulse.security.AccessScope;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;
import com.urbanpulse.events.ComplaintOutbox;

import java.time.Duration;
import java.time.Instant;
import java.util.List;

/**
 * The citizen's side of a complaint, keyed by its public ticket id: track it, add
 * photos, and say whether the fix really worked.
 *
 * Holding the ticket id is the citizen's proof of filing (like a courier receipt),
 * so these operations need no login. When the citizen says a "resolved" complaint
 * is not actually solved, it is reopened with a fresh SLA window and moved one
 * step up the {@link EscalationLadder}: first to the department's Supervisor, then
 * to the Municipal Commissioner.
 */
@Service
public class TicketService {

    /** Recorded as {@code changedBy} on history rows written because of citizen feedback. */
    public static final String FEEDBACK_ACTOR = "citizen-feedback";
    public static final int MAX_IMAGES_PER_COMPLAINT = 5;

    private final ComplaintRepository complaints;
    private final StatusHistoryRepository history;
    private final ComplaintImageRepository images;
    private final ComplaintFeedbackRepository feedback;
    private final ComplaintService complaintService;
    private final ImageStorage storage;
    private final SlaPolicy sla;
    private final ComplaintEventPublisher events;
    private final EscalationNotifier notifier;
    private final TransactionTemplate tx;
    private final ComplaintOutbox outbox;
    private final AccessScope scope;

    public TicketService(ComplaintRepository complaints, StatusHistoryRepository history,
                         ComplaintImageRepository images, ComplaintFeedbackRepository feedback,
                         ComplaintService complaintService, ImageStorage storage, SlaPolicy sla,
                         ComplaintEventPublisher events, EscalationNotifier notifier,
                         TransactionTemplate tx, AccessScope scope, ComplaintOutbox outbox) {
        this.complaints = complaints;
        this.history = history;
        this.images = images;
        this.feedback = feedback;
        this.complaintService = complaintService;
        this.storage = storage;
        this.sla = sla;
        this.events = events;
        this.notifier = notifier;
        this.tx = tx;
        this.scope = scope;
        this.outbox = outbox;
    }

    /** File a complaint (logged in or not) and return its ticket. */
    public TicketView file(ComplaintRequest request) {
        return view(complaintService.create(request));
    }

    public TicketView track(String rawTicketId) {
        return view(byTicket(rawTicketId));
    }

    /** A citizen's photo of the problem. */
    public ComplaintImage addReportPhoto(String rawTicketId, byte[] bytes) {
        return addPhoto(byTicket(rawTicketId), ImageKind.REPORT, bytes);
    }

    /** An official's photo, normally showing the fix. Department-scoped like every official action. */
    public ComplaintImage addOfficialPhoto(Long complaintId, ImageKind kind, byte[] bytes) {
        return addPhoto(complaintService.findById(complaintId), kind == null ? ImageKind.RESOLUTION : kind, bytes);
    }

    public List<ComplaintImage> photos(Long complaintId) {
        complaintService.findById(complaintId);
        return images.findByComplaintIdOrderByUploadedAtAscIdAsc(complaintId);
    }

    public List<ComplaintFeedback> feedbackFor(Long complaintId) {
        complaintService.findById(complaintId);
        return feedback.findByComplaintIdOrderByCreatedAtAscIdAsc(complaintId);
    }

    /**
     * Record the citizen's verdict on a resolution. Only while the complaint is
     * RESOLVED, and once per resolution. If they say it is not solved, the
     * complaint goes back to IN_PROGRESS with a new SLA deadline and climbs one
     * step up the escalation ladder.
     */
    public TicketView giveFeedback(String rawTicketId, FeedbackRequest request) {
        Complaint c = byTicket(rawTicketId);
        if (c.getStatus() != Status.RESOLVED) {
            throw new FeedbackNotAllowedException(
                    "Feedback opens once the department marks the complaint resolved (it is " + c.getStatus() + " now)");
        }
        int cycle = c.getReopenCount();
        if (feedback.existsByComplaintIdAndCycle(c.getId(), cycle)) {
            throw new FeedbackNotAllowedException("Feedback for this resolution has already been given");
        }
        boolean reopen = !Boolean.TRUE.equals(request.getResolved());
        Instant now = Instant.now();
        String comment = request.getComment() == null || request.getComment().isBlank() ? null : request.getComment().trim();

        try {
            tx.executeWithoutResult(s -> {
                feedback.saveAndFlush(new ComplaintFeedback(c.getId(), cycle, request.getRating(), !reopen, comment, now));
                if (reopen) {
                    int level = Math.min(c.getEscalationLevel() + 1, EscalationLadder.TOP);
                    c.setStatus(Status.IN_PROGRESS);
                    c.setResolvedAt(null);
                    c.setReopenCount(cycle + 1);
                    c.setSlaDeadline(now.plus(sla.turnaroundFor(c.getCategory())));
                    c.setEscalationLevel(level);
                    c.setEscalatedAt(now);
                    c.setEscalatedTo(EscalationLadder.holder(level, c.getDepartment()));
                    complaints.save(c);
                    history.save(new StatusHistoryEntry(c.getId(), Status.RESOLVED, Status.IN_PROGRESS, now, FEEDBACK_ACTOR));
                    outbox.record(ComplaintOutbox.STATUS_CHANGED, c);
                    outbox.record(ComplaintOutbox.ESCALATED, c);
                }
            });
        } catch (DataIntegrityViolationException e) {
            // Two submissions raced; the unique (complaint, cycle) constraint let only one in.
            throw new FeedbackNotAllowedException("Feedback for this resolution has already been given");
        }

        if (reopen) {
            events.statusChanged(c);
            events.escalated(c);
            notifier.escalated(c, "the citizen reported the problem is not solved");
        }
        return view(complaints.findById(c.getId()).orElseThrow());
    }

    private ComplaintImage addPhoto(Complaint c, ImageKind kind, byte[] bytes) {
        if (images.countByComplaintId(c.getId()) >= MAX_IMAGES_PER_COMPLAINT) {
            throw new FeedbackNotAllowedException("A complaint can have at most " + MAX_IMAGES_PER_COMPLAINT + " photos");
        }
        ImageStorage.Stored stored = storage.save(bytes);
        try {
            return images.save(new ComplaintImage(c.getId(), kind, stored.name(), stored.contentType(),
                    stored.size(), Instant.now(), scope.username()));
        } catch (RuntimeException e) {
            storage.delete(stored.name());
            throw e;
        }
    }

    /** The complaint behind a ticket id; 404 if there is none. */
    public Complaint complaintFor(String rawTicketId) {
        return byTicket(rawTicketId);
    }

    private Complaint byTicket(String raw) {
        String ticketId = TicketIds.normalize(raw);
        if (ticketId == null) {
            throw new TicketNotFoundException();
        }
        return complaints.findByTicketId(ticketId).orElseThrow(TicketNotFoundException::new);
    }

    TicketView view(Complaint c) {
        Instant now = Instant.now();
        boolean open = c.getStatus() != Status.RESOLVED;
        List<TicketView.TimelineEntry> timeline = history.findByComplaintIdOrderByChangedAtAscIdAsc(c.getId()).stream()
                .map(h -> new TicketView.TimelineEntry(h.getFromStatus(), h.getToStatus(), h.getChangedAt(),
                        h.getFromStatus() == null ? "Citizen"
                                : FEEDBACK_ACTOR.equals(h.getChangedBy()) ? "Citizen feedback" : "Department"))
                .toList();
        List<ComplaintFeedback> given = feedback.findByComplaintIdOrderByCreatedAtAscIdAsc(c.getId());
        boolean feedbackOpen = !open && given.stream().noneMatch(f -> f.getCycle() == c.getReopenCount());
        return new TicketView(
                c.getTicketId(), c.getCategory(), c.getDescription(), c.getDepartment(), c.getStatus(),
                c.getLatitude(), c.getLongitude(), c.getCreatedAt(), c.getSlaDeadline(), c.getResolvedAt(),
                open && c.getSlaDeadline() != null && c.getSlaDeadline().isBefore(now),
                c.getEscalationLevel(), EscalationLadder.holder(c.getEscalationLevel(), c.getDepartment()),
                c.getEscalatedAt(), c.getReopenCount(), feedbackOpen, timeline,
                images.findByComplaintIdOrderByUploadedAtAscIdAsc(c.getId()), given,
                EscalationLadder.steps(c.getDepartment(), describe(sla.turnaroundFor(c.getCategory()))));
    }

    static String describe(Duration d) {
        long days = d.toDays();
        return days == 1 ? "1 day" : days + " days";
    }
}

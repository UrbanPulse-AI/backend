package com.urbanpulse.service;

import com.urbanpulse.api.ComplaintRequest;
import com.urbanpulse.classifier.CategoryClassifier;
import com.urbanpulse.classifier.Prediction;
import com.urbanpulse.classifier.RoutingClassifier;
import com.urbanpulse.model.Category;
import com.urbanpulse.model.Complaint;
import com.urbanpulse.model.Status;
import com.urbanpulse.model.StatusHistoryEntry;
import com.urbanpulse.repository.ComplaintRepository;
import com.urbanpulse.repository.StatusHistoryRepository;
import org.springframework.data.domain.Sort;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Instant;
import java.util.List;

/**
 * Business logic for complaints: applies server-set defaults, routes the
 * complaint to a department via the classifier, and persists it.
 */
@Service
public class ComplaintService {

    private final ComplaintRepository repository;
    private final RoutingClassifier classifier;
    private final CategoryClassifier categoryClassifier;
    private final SlaPolicy slaPolicy;
    private final ComplaintEventPublisher events;
    private final StatusHistoryRepository historyRepository;
    private final TransactionTemplate tx;

    public ComplaintService(ComplaintRepository repository, RoutingClassifier classifier,
                            CategoryClassifier categoryClassifier, SlaPolicy slaPolicy,
                            ComplaintEventPublisher events, StatusHistoryRepository historyRepository,
                            TransactionTemplate tx) {
        this.repository = repository;
        this.classifier = classifier;
        this.categoryClassifier = categoryClassifier;
        this.slaPolicy = slaPolicy;
        this.events = events;
        this.historyRepository = historyRepository;
        this.tx = tx;
    }

    /**
     * Create and persist a complaint from a client request.
     * If the citizen chose a category it is used as-is; otherwise the category is
     * inferred from the description (rejected if the classifier isn't confident).
     * Server sets status (RECEIVED), createdAt, department (via classifier),
     * and slaDeadline (via SlaPolicy, based on category).
     */
    public Complaint create(ComplaintRequest request) {
        Category category = request.getCategory();
        Double confidence = null;
        if (category == null) {
            Prediction prediction = categoryClassifier.predict(request.getDescription());
            if (!prediction.isConfident()) {
                throw new CategoryNotInferredException(prediction);
            }
            category = prediction.category();
            confidence = prediction.confidence();
        }

        Complaint complaint = new Complaint();
        complaint.setDescription(request.getDescription());
        complaint.setCategory(category);
        complaint.setCategoryConfidence(confidence);
        complaint.setLatitude(request.getLatitude());
        complaint.setLongitude(request.getLongitude());

        Instant now = Instant.now();
        complaint.setStatus(Status.RECEIVED);
        complaint.setCreatedAt(now);
        complaint.setDepartment(classifier.routeToDepartment(category));
        complaint.setSlaDeadline(slaPolicy.deadlineFor(category, now));

        // Complaint and its first history row commit together; the live event is
        // sent only after the commit so a subscriber's follow-up GET always finds it.
        Complaint saved = tx.execute(status -> {
            Complaint c = repository.save(complaint);
            historyRepository.save(new StatusHistoryEntry(c.getId(), null, Status.RECEIVED, now, null));
            return c;
        });
        events.created(saved);
        return saved;
    }

    /** The status trail of a complaint, oldest first. 404 if the complaint doesn't exist. */
    public List<StatusHistoryEntry> history(Long id) {
        findById(id);
        return historyRepository.findByComplaintIdOrderByChangedAtAscIdAsc(id);
    }

    public List<Complaint> findAll() {
        return repository.findAll();
    }

    /** List complaints, newest first, optionally filtered by status/category/department. */
    public List<Complaint> search(Status status, Category category, String department) {
        Specification<Complaint> spec = Specification.where(null);
        if (status != null) {
            spec = spec.and((root, q, cb) -> cb.equal(root.get("status"), status));
        }
        if (category != null) {
            spec = spec.and((root, q, cb) -> cb.equal(root.get("category"), category));
        }
        if (department != null && !department.isBlank()) {
            spec = spec.and((root, q, cb) -> cb.equal(root.get("department"), department));
        }
        return repository.findAll(spec, Sort.by(Sort.Direction.DESC, "createdAt"));
    }

    /** Open complaints already past their SLA deadline, most overdue first. */
    public List<Complaint> findOverdue() {
        return repository.findBySlaDeadlineBeforeAndStatusNotOrderBySlaDeadlineAsc(Instant.now(), Status.RESOLVED);
    }

    /** Complaints the SLA job has escalated, most recently escalated first. */
    public List<Complaint> findEscalated() {
        return repository.findByEscalatedAtIsNotNullOrderByEscalatedAtDesc();
    }

    public Complaint findById(Long id) {
        return repository.findById(id)
                .orElseThrow(() -> new ComplaintNotFoundException(id));
    }

    /**
     * Admin status transition. Enforces the lifecycle in {@link Status} and
     * stamps/clears {@code resolvedAt} so SLA compliance can be measured.
     */
    public Complaint updateStatus(Long id, Status newStatus) {
        if (newStatus == null) {
            throw new IllegalArgumentException("status is required");
        }
        Complaint complaint = findById(id);
        if (!complaint.getStatus().canTransitionTo(newStatus)) {
            throw new InvalidStatusTransitionException(complaint.getStatus(), newStatus);
        }
        Status previous = complaint.getStatus();
        Instant now = Instant.now();
        complaint.setStatus(newStatus);
        complaint.setResolvedAt(newStatus == Status.RESOLVED ? now : null);
        Complaint saved = tx.execute(status -> {
            Complaint c = repository.save(complaint);
            historyRepository.save(new StatusHistoryEntry(c.getId(), previous, newStatus, now, null));
            return c;
        });
        events.statusChanged(saved);
        return saved;
    }
}

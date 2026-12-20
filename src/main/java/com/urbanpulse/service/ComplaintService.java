package com.urbanpulse.service;

import com.urbanpulse.api.ComplaintRequest;
import com.urbanpulse.classifier.CategoryResolver;
import com.urbanpulse.classifier.DecidedBy;
import com.urbanpulse.classifier.RoutingClassifier;
import com.urbanpulse.model.Category;
import com.urbanpulse.model.Complaint;
import com.urbanpulse.model.Status;
import com.urbanpulse.model.StatusHistoryEntry;
import com.urbanpulse.repository.ComplaintRepository;
import com.urbanpulse.repository.StatusHistoryRepository;
import com.urbanpulse.security.AccessScope;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;
import com.urbanpulse.events.ComplaintOutbox;

import java.time.Instant;
import java.util.List;

/**
 * Business logic for complaints: applies server-set defaults, routes the
 * complaint to a department via the classifier, and persists it.
 */
@Service
public class ComplaintService {

    public static final int MAX_PAGE_SIZE = 100;
    private static final Sort NEWEST_FIRST = Sort.by(Sort.Direction.DESC, "createdAt").and(Sort.by(Sort.Direction.DESC, "id"));

    private final ComplaintRepository repository;
    private final RoutingClassifier classifier;
    private final CategoryResolver categoryResolver;
    private final SlaPolicy slaPolicy;
    private final ComplaintEventPublisher events;
    private final StatusHistoryRepository historyRepository;
    private final TransactionTemplate tx;
    private final AccessScope scope;
    private final ComplaintOutbox outbox;

    public ComplaintService(ComplaintRepository repository, RoutingClassifier classifier,
                            CategoryResolver categoryResolver, SlaPolicy slaPolicy,
                            ComplaintEventPublisher events, StatusHistoryRepository historyRepository,
                            TransactionTemplate tx, AccessScope scope, ComplaintOutbox outbox) {
        this.repository = repository;
        this.classifier = classifier;
        this.categoryResolver = categoryResolver;
        this.slaPolicy = slaPolicy;
        this.events = events;
        this.historyRepository = historyRepository;
        this.tx = tx;
        this.scope = scope;
        this.outbox = outbox;
    }

    /**
     * Create and persist a complaint from a client request.
     * If the citizen chose a category it is used as-is; otherwise the category is
     * inferred from the description: Naive Bayes, then the LLM fallback if configured
     * (rejected with a 400 if neither is confident). This runs before the transaction
     * starts, so a slow LLM call never holds a database connection.
     * Server sets status (RECEIVED), createdAt, department (via classifier),
     * and slaDeadline (via SlaPolicy, based on category).
     */
    public Complaint create(ComplaintRequest request) {
        Category category = request.getCategory();
        Double confidence = null;
        if (category == null) {
            CategoryResolver.Decision decision = categoryResolver.resolve(request.getDescription());
            if (!decision.isDecided()) {
                throw new CategoryNotInferredException(decision.prediction());
            }
            category = decision.category();
            // A probability exists only for Naive Bayes; an LLM answer has none.
            confidence = decision.decidedBy() == DecidedBy.NAIVE_BAYES ? decision.prediction().confidence() : null;
        }

        Complaint complaint = new Complaint();
        complaint.setDescription(request.getDescription());
        complaint.setCategory(category);
        complaint.setCategoryConfidence(confidence);
        complaint.setLatitude(request.getLatitude());
        complaint.setLongitude(request.getLongitude());
        complaint.setFiledBy(scope.username());

        Instant now = Instant.now();
        complaint.setStatus(Status.RECEIVED);
        complaint.setCreatedAt(now);
        complaint.setDepartment(classifier.routeToDepartment(category));
        complaint.setSlaDeadline(slaPolicy.deadlineFor(category, now));

        // Complaint and its first history row commit together; the live event is
        // sent only after the commit so a subscriber's follow-up GET always finds it.
        String actor = scope.username();
        Complaint saved = tx.execute(status -> {
            Complaint c = repository.save(complaint);
            historyRepository.save(new StatusHistoryEntry(c.getId(), null, Status.RECEIVED, now, actor));
            outbox.record(ComplaintOutbox.CREATED, c);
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

    /**
     * List complaints, newest first, optionally filtered by status/category/department.
     * A logged-in OFFICIAL always gets only their own department, whatever they ask for.
     */
    public List<Complaint> search(Status status, Category category, String department) {
        Specification<Complaint> spec = filters(status, category, department);
        return spec == null ? List.of() : repository.findAll(spec, NEWEST_FIRST);
    }

    /** Same as {@link #search} but one page at a time (page is 0-based, size 1..100). */
    public Page<Complaint> searchPage(Status status, Category category, String department, int page, int size) {
        if (page < 0) {
            throw new IllegalArgumentException("page must be 0 or more");
        }
        if (size < 1 || size > MAX_PAGE_SIZE) {
            throw new IllegalArgumentException("size must be between 1 and " + MAX_PAGE_SIZE);
        }
        PageRequest request = PageRequest.of(page, size, NEWEST_FIRST);
        Specification<Complaint> spec = filters(status, category, department);
        return spec == null ? Page.empty(request) : repository.findAll(spec, request);
    }

    /** Complaints filed by the logged-in user, newest first; empty when nobody is logged in. */
    public List<Complaint> mine() {
        String user = scope.username();
        if (user == null) {
            return List.of();
        }
        return repository.findByFiledByOrderByCreatedAtDesc(user);
    }

    /**
     * Builds the filter. A logged-in OFFICIAL always gets only their own department,
     * whatever they ask for; returns null when such a caller has no known department
     * (fail closed: they see nothing).
     */
    private Specification<Complaint> filters(Status status, Category category, String department) {
        if (scope.isRestricted()) {
            department = scope.department().orElse(null);
            if (department == null) {
                return null;
            }
        }
        Specification<Complaint> spec = Specification.where(null);
        if (status != null) {
            spec = spec.and((root, q, cb) -> cb.equal(root.get("status"), status));
        }
        if (category != null) {
            spec = spec.and((root, q, cb) -> cb.equal(root.get("category"), category));
        }
        if (department != null && !department.isBlank()) {
            String dept = department;
            spec = spec.and((root, q, cb) -> cb.equal(root.get("department"), dept));
        }
        return spec;
    }

    /** Open complaints already past their SLA deadline, most overdue first. */
    public List<Complaint> findOverdue() {
        return repository.findBySlaDeadlineBeforeAndStatusNotOrderBySlaDeadlineAsc(Instant.now(), Status.RESOLVED)
                .stream().filter(scope::allows).toList();
    }

    /** Complaints the SLA job has escalated, most recently escalated first. */
    public List<Complaint> findEscalated() {
        return repository.findByEscalatedAtIsNotNullOrderByEscalatedAtDesc()
                .stream().filter(scope::allows).toList();
    }

    /**
     * Fetch one complaint. 404 if it doesn't exist; 403 if the caller is an OFFICIAL
     * and it belongs to another department. Every single-complaint operation
     * (get, history, guidance, status change) goes through here.
     */
    public Complaint findById(Long id) {
        Complaint complaint = repository.findById(id)
                .orElseThrow(() -> new ComplaintNotFoundException(id));
        if (!scope.allows(complaint)) {
            throw new AccessDeniedException("This complaint belongs to another department");
        }
        return complaint;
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
        String actor = scope.username();
        complaint.setStatus(newStatus);
        complaint.setResolvedAt(newStatus == Status.RESOLVED ? now : null);
        Complaint saved = tx.execute(status -> {
            Complaint c = repository.save(complaint);
            historyRepository.save(new StatusHistoryEntry(c.getId(), previous, newStatus, now, actor));
            outbox.record(ComplaintOutbox.STATUS_CHANGED, c);
            return c;
        });
        events.statusChanged(saved);
        return saved;
    }
}

package com.urbanpulse.service;

import com.urbanpulse.api.ComplaintRequest;
import com.urbanpulse.classifier.RoutingClassifier;
import com.urbanpulse.model.Category;
import com.urbanpulse.model.Complaint;
import com.urbanpulse.model.Status;
import com.urbanpulse.repository.ComplaintRepository;
import org.springframework.data.domain.Sort;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.stereotype.Service;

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
    private final SlaPolicy slaPolicy;

    public ComplaintService(ComplaintRepository repository, RoutingClassifier classifier, SlaPolicy slaPolicy) {
        this.repository = repository;
        this.classifier = classifier;
        this.slaPolicy = slaPolicy;
    }

    /**
     * Create and persist a complaint from a client request.
     * Server sets status (RECEIVED), createdAt, department (via classifier),
     * and slaDeadline (via SlaPolicy, based on category).
     */
    public Complaint create(ComplaintRequest request) {
        Complaint complaint = new Complaint();
        complaint.setDescription(request.getDescription());
        complaint.setCategory(request.getCategory());
        complaint.setLatitude(request.getLatitude());
        complaint.setLongitude(request.getLongitude());

        Instant now = Instant.now();
        complaint.setStatus(Status.RECEIVED);
        complaint.setCreatedAt(now);
        complaint.setDepartment(classifier.routeToDepartment(request.getCategory()));
        complaint.setSlaDeadline(slaPolicy.deadlineFor(request.getCategory(), now));

        return repository.save(complaint);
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
        complaint.setStatus(newStatus);
        complaint.setResolvedAt(newStatus == Status.RESOLVED ? Instant.now() : null);
        return repository.save(complaint);
    }
}

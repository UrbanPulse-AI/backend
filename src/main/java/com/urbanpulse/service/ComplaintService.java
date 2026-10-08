package com.urbanpulse.service;

import com.urbanpulse.api.ComplaintRequest;
import com.urbanpulse.classifier.RoutingClassifier;
import com.urbanpulse.model.Complaint;
import com.urbanpulse.model.Status;
import com.urbanpulse.repository.ComplaintRepository;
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

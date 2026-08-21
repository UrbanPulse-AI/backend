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

    public ComplaintService(ComplaintRepository repository, RoutingClassifier classifier) {
        this.repository = repository;
        this.classifier = classifier;
    }

    /**
     * Create and persist a complaint from a client request.
     * Server sets status (RECEIVED), createdAt, and department (via classifier).
     */
    public Complaint create(ComplaintRequest request) {
        Complaint complaint = new Complaint();
        complaint.setDescription(request.getDescription());
        complaint.setCategory(request.getCategory());
        complaint.setLatitude(request.getLatitude());
        complaint.setLongitude(request.getLongitude());

        complaint.setStatus(Status.RECEIVED);
        complaint.setCreatedAt(Instant.now());
        complaint.setDepartment(classifier.routeToDepartment(request.getCategory()));

        return repository.save(complaint);
    }

    public List<Complaint> findAll() {
        return repository.findAll();
    }

    public Complaint findById(Long id) {
        return repository.findById(id)
                .orElseThrow(() -> new ComplaintNotFoundException(id));
    }
}

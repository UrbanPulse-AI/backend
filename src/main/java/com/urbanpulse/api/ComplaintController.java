package com.urbanpulse.api;

import com.urbanpulse.model.Complaint;
import com.urbanpulse.service.ClusteringService;
import com.urbanpulse.service.ComplaintService;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/**
 * REST API for municipal complaints.
 */
@RestController
@RequestMapping("/api/complaints")
public class ComplaintController {

    private final ComplaintService service;
    private final ClusteringService clusteringService;

    public ComplaintController(ComplaintService service, ClusteringService clusteringService) {
        this.service = service;
        this.clusteringService = clusteringService;
    }

    /** Create a complaint. Server sets id, status, department, createdAt. */
    @PostMapping
    public ResponseEntity<Complaint> create(@Valid @RequestBody ComplaintRequest request) {
        Complaint saved = service.create(request);
        return ResponseEntity.status(HttpStatus.CREATED).body(saved);
    }

    /** List all complaints. */
    @GetMapping
    public List<Complaint> findAll() {
        return service.findAll();
    }

    /** Fetch a single complaint. 404 if the id doesn't exist. */
    @GetMapping("/{id}")
    public Complaint findById(@PathVariable Long id) {
        return service.findById(id);
    }

    /** Admin status transition. 404 if the id doesn't exist, 400 if status is missing/invalid. */
    @PatchMapping("/{id}/status")
    public Complaint updateStatus(@PathVariable Long id, @RequestBody StatusUpdateRequest request) {
        return service.updateStatus(id, request.getStatus());
    }

    /**
     * Groups of likely-duplicate complaints (same category, mutually within
     * radiusMeters of each other). Only groups of 2+ are returned.
     */
    @GetMapping("/clusters")
    public List<ComplaintCluster> findDuplicateClusters(
            @RequestParam(defaultValue = "150") double radiusMeters) {
        return clusteringService.findDuplicateClusters(radiusMeters);
    }
}

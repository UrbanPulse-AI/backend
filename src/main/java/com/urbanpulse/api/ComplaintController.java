package com.urbanpulse.api;

import com.urbanpulse.model.Category;
import com.urbanpulse.model.Complaint;
import com.urbanpulse.model.ComplaintFeedback;
import com.urbanpulse.model.ComplaintImage;
import com.urbanpulse.model.ImageKind;
import com.urbanpulse.model.Status;
import com.urbanpulse.model.StatusHistoryEntry;
import com.urbanpulse.service.ClusteringService;
import com.urbanpulse.service.ComplaintService;
import com.urbanpulse.security.AccessScope;
import com.urbanpulse.service.EscalationService;
import com.urbanpulse.service.StatsService;
import com.urbanpulse.service.TicketService;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;

import java.util.List;
import java.util.Map;

/**
 * REST API for municipal complaints.
 */
@RestController
@RequestMapping("/api/complaints")
public class ComplaintController {

    private final ComplaintService service;
    private final ClusteringService clusteringService;
    private final StatsService statsService;
    private final EscalationService escalationService;
    private final AccessScope scope;
    private final TicketService tickets;

    public ComplaintController(ComplaintService service, ClusteringService clusteringService,
                               StatsService statsService, EscalationService escalationService,
                               AccessScope scope, TicketService tickets) {
        this.tickets = tickets;
        this.service = service;
        this.clusteringService = clusteringService;
        this.statsService = statsService;
        this.escalationService = escalationService;
        this.scope = scope;
    }

    /** Create a complaint. Server sets id, status, department, createdAt. */
    @PostMapping
    public ResponseEntity<Complaint> create(@Valid @RequestBody ComplaintRequest request) {
        Complaint saved = service.create(request);
        return ResponseEntity.status(HttpStatus.CREATED).body(saved);
    }

    /**
     * List complaints (newest first). Optional filters: status, category, department.
     * Without {@code page} the whole list comes back as an array; with {@code page}
     * (0-based) and optional {@code size} (default 20, max 100) it comes back as a
     * {@link PageResponse}.
     */
    @GetMapping
    public Object findAll(
            @RequestParam(required = false) Status status,
            @RequestParam(required = false) Category category,
            @RequestParam(required = false) String department,
            @RequestParam(required = false) Integer page,
            @RequestParam(defaultValue = "20") int size) {
        if (page == null) {
            return service.search(status, category, department);
        }
        return PageResponse.of(service.searchPage(status, category, department, page, size));
    }

    /** Complaints the logged-in user filed, newest first (empty when login is off). */
    @GetMapping("/mine")
    public List<Complaint> mine() {
        return service.mine();
    }

    /** Open complaints that have passed their SLA deadline, most overdue first. */
    @GetMapping("/overdue")
    public List<Complaint> findOverdue() {
        return service.findOverdue();
    }

    /** Complaints the SLA job has escalated, most recently escalated first. */
    @GetMapping("/escalated")
    public List<Complaint> findEscalated() {
        return service.findEscalated();
    }

    /**
     * Run the SLA escalation check now (the scheduler does the same on a timer).
     * Each overdue, open complaint is escalated once; repeat calls return 0.
     */
    @PostMapping("/escalate-overdue")
    public Map<String, Object> escalateOverdue() {
        // The check itself covers every department (like the scheduler); the response
        // lists only what the caller is allowed to see.
        List<Complaint> visible = escalationService.escalateOverdue().stream().filter(scope::allows).toList();
        return Map.of("escalated", visible.size(),
                "complaintIds", visible.stream().map(Complaint::getId).toList());
    }

    /** Aggregate accountability metrics for the dashboard. */
    @GetMapping("/stats")
    public ComplaintStats stats() {
        return statsService.compute();
    }

    /** Fetch a single complaint. 404 if the id doesn't exist. */
    @GetMapping("/{id}")
    public Complaint findById(@PathVariable Long id) {
        return service.findById(id);
    }

    /** Every status change of a complaint, oldest first (the first entry is the filing itself). */
    @GetMapping("/{id}/history")
    public List<StatusHistoryEntry> history(@PathVariable Long id) {
        return service.history(id);
    }

    /** Photos of a complaint: the citizen's REPORT photos and the department's RESOLUTION photos. */
    @GetMapping("/{id}/images")
    public List<ComplaintImage> images(@PathVariable Long id) {
        return tickets.photos(id);
    }

    /**
     * An official adds a photo, by default a RESOLUTION photo showing the fix
     * (JPEG/PNG/WebP, max 5 MB, max 5 per complaint). Form field: {@code file}.
     */
    @PostMapping(path = "/{id}/images", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    public ResponseEntity<ComplaintImage> addImage(@PathVariable Long id, @RequestParam("file") MultipartFile file,
                                                   @RequestParam(defaultValue = "RESOLUTION") ImageKind kind)
            throws IOException {
        return ResponseEntity.status(HttpStatus.CREATED).body(tickets.addOfficialPhoto(id, kind, file.getBytes()));
    }

    /** The citizen's feedback on each resolution of this complaint, oldest first. */
    @GetMapping("/{id}/feedback")
    public List<ComplaintFeedback> feedback(@PathVariable Long id) {
        return tickets.feedbackFor(id);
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

package com.urbanpulse.api;

import com.urbanpulse.model.ComplaintImage;
import com.urbanpulse.repository.ComplaintImageRepository;
import com.urbanpulse.repository.ComplaintRepository;
import com.urbanpulse.service.DepartmentDirectory;
import com.urbanpulse.service.Guidance;
import com.urbanpulse.service.GuidanceService;
import com.urbanpulse.service.ImageStorage;
import com.urbanpulse.service.TicketService;
import com.urbanpulse.service.TicketView;
import jakarta.validation.Valid;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.time.Duration;
import java.time.Instant;
import java.util.List;

/**
 * The public portal's API: no login needed, even when login is on.
 *
 * A citizen files a complaint and gets a ticket id; with that id they can track
 * it, add photos and, once it is resolved, say whether it really is. Anyone can
 * read the department directory (who handles what, deadlines, escalation) and a
 * map of complaints without descriptions or names.
 */
@RestController
@RequestMapping("/api/public")
public class PublicController {

    private static final int MAP_LIMIT = 500;

    private final TicketService tickets;
    private final DepartmentDirectory directory;
    private final ComplaintRepository complaints;
    private final ComplaintImageRepository imageRows;
    private final ImageStorage storage;
    private final GuidanceService guidance;

    public PublicController(TicketService tickets, DepartmentDirectory directory, ComplaintRepository complaints,
                            ComplaintImageRepository imageRows, ImageStorage storage, GuidanceService guidance) {
        this.guidance = guidance;
        this.tickets = tickets;
        this.directory = directory;
        this.complaints = complaints;
        this.imageRows = imageRows;
        this.storage = storage;
    }

    /** Which problem goes to which department, the deadline, and the escalation path. */
    @GetMapping("/departments")
    public List<DepartmentDirectory.Department> departments() {
        return directory.departments();
    }

    /** File a complaint without logging in. The response carries the ticket id to keep. */
    @PostMapping("/complaints")
    public ResponseEntity<TicketView> file(@Valid @RequestBody ComplaintRequest request) {
        return ResponseEntity.status(HttpStatus.CREATED).body(tickets.file(request));
    }

    /** The latest complaints as map markers (newest first, at most 500). */
    @GetMapping("/complaints")
    public List<PublicMarker> map() {
        Instant now = Instant.now();
        return complaints.findAll(PageRequest.of(0, MAP_LIMIT, Sort.by(Sort.Direction.DESC, "createdAt")))
                .map(c -> PublicMarker.of(c, now)).getContent();
    }

    /** Track a complaint by its ticket id (case and the "UP-" prefix are optional). */
    @GetMapping("/tickets/{ticketId}")
    public TicketView track(@PathVariable String ticketId) {
        return tickets.track(ticketId);
    }

    /** Which office to visit, what to say (quoting the ticket id) and what to bring. */
    @GetMapping("/tickets/{ticketId}/guidance")
    public Guidance guidance(@PathVariable String ticketId) {
        var complaint = tickets.complaintFor(ticketId);
        return guidance.forComplaint(complaint, complaint.getTicketId());
    }

    /** The citizen's verdict once the complaint is resolved; "not solved" reopens and escalates it. */
    @PostMapping("/tickets/{ticketId}/feedback")
    public TicketView feedback(@PathVariable String ticketId, @Valid @RequestBody FeedbackRequest request) {
        return tickets.giveFeedback(ticketId, request);
    }

    /** Add a photo of the problem (JPEG/PNG/WebP, max 5 MB, max 5 per complaint). Form field: {@code file}. */
    @PostMapping(path = "/tickets/{ticketId}/images", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    public ResponseEntity<ComplaintImage> addPhoto(@PathVariable String ticketId,
                                                   @RequestParam("file") MultipartFile file) throws IOException {
        return ResponseEntity.status(HttpStatus.CREATED).body(tickets.addReportPhoto(ticketId, file.getBytes()));
    }

    /** A complaint photo. The name is a random UUID handed out with the complaint, so it is not guessable. */
    @GetMapping("/images/{name}")
    public ResponseEntity<byte[]> image(@PathVariable String name) {
        return imageRows.findByStoredName(name)
                .flatMap(row -> storage.load(name).map(bytes -> ResponseEntity.ok()
                        .contentType(MediaType.parseMediaType(row.getContentType()))
                        .cacheControl(CacheControl.maxAge(Duration.ofDays(7)))
                        .header("X-Content-Type-Options", "nosniff")
                        .body(bytes)))
                .orElse(ResponseEntity.notFound().build());
    }
}

package com.urbanpulse.api;

import com.urbanpulse.service.ComplaintService;
import com.urbanpulse.service.Guidance;
import com.urbanpulse.service.GuidanceService;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** Office, script and checklist guidance for a filed complaint. */
@RestController
@RequestMapping("/api/complaints")
public class GuidanceController {

    private final ComplaintService complaints;
    private final GuidanceService guidance;

    public GuidanceController(ComplaintService complaints, GuidanceService guidance) {
        this.complaints = complaints;
        this.guidance = guidance;
    }

    /** Where to go, what to say and what to bring. 404 if the complaint doesn't exist. */
    @GetMapping("/{id}/guidance")
    public Guidance guidance(@PathVariable Long id) {
        return guidance.forComplaint(complaints.findById(id));
    }
}

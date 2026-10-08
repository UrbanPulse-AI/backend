package com.urbanpulse.service;

import com.urbanpulse.model.Complaint;

/**
 * Message pushed to {@code /topic/complaints}.
 *
 * @param type      {@code CREATED}, {@code STATUS_CHANGED} or {@code ESCALATED}
 * @param complaint the complaint as it is after the change
 */
public record ComplaintEvent(String type, Complaint complaint) {

    public static final String CREATED = "CREATED";
    public static final String STATUS_CHANGED = "STATUS_CHANGED";
    public static final String ESCALATED = "ESCALATED";
}

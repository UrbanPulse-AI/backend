package com.urbanpulse.api;

import com.urbanpulse.model.Category;

/**
 * Inbound payload for creating a complaint.
 *
 * Only citizen-supplied fields are accepted here; id, status, department, and
 * createdAt are set by the server, not the client.
 */
public class ComplaintRequest {

    private String description;
    private Category category;
    private double latitude;
    private double longitude;

    public String getDescription() {
        return description;
    }

    public void setDescription(String description) {
        this.description = description;
    }

    public Category getCategory() {
        return category;
    }

    public void setCategory(Category category) {
        this.category = category;
    }

    public double getLatitude() {
        return latitude;
    }

    public void setLatitude(double latitude) {
        this.latitude = latitude;
    }

    public double getLongitude() {
        return longitude;
    }

    public void setLongitude(double longitude) {
        this.longitude = longitude;
    }
}

package com.urbanpulse.api;

import com.urbanpulse.model.Category;

import java.util.List;

/**
 * A group of likely-duplicate complaints: same category, mutually within the
 * clustering radius (single-linkage). Members are always the same category
 * and the center is the plain average of member coordinates.
 */
public class ComplaintCluster {

    private final Category category;
    private final double centerLatitude;
    private final double centerLongitude;
    private final List<Long> complaintIds;

    public ComplaintCluster(Category category, double centerLatitude, double centerLongitude, List<Long> complaintIds) {
        this.category = category;
        this.centerLatitude = centerLatitude;
        this.centerLongitude = centerLongitude;
        this.complaintIds = complaintIds;
    }

    public Category getCategory() {
        return category;
    }

    public double getCenterLatitude() {
        return centerLatitude;
    }

    public double getCenterLongitude() {
        return centerLongitude;
    }

    public List<Long> getComplaintIds() {
        return complaintIds;
    }

    public int getCount() {
        return complaintIds.size();
    }
}

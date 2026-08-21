package com.urbanpulse.classifier;

import com.urbanpulse.model.Category;
import org.springframework.stereotype.Component;

/**
 * Routing intent classifier.
 *
 * STUB (skeleton stage): maps a complaint {@link Category} to the responsible
 * municipal department via a hard-coded lookup. This is the seam where the real
 * ML/NLP intent classifier (over free-text complaint descriptions) will plug in
 * later without changing callers.
 */
@Component
public class RoutingClassifier {

    /**
     * Resolve the municipal department that should own a complaint of the given category.
     *
     * @param category the complaint category (may be null)
     * @return department name, or "Unassigned" if it cannot be routed yet
     */
    public String routeToDepartment(Category category) {
        if (category == null) {
            return "Unassigned";
        }
        return switch (category) {
            case POTHOLE, DRAINAGE -> "Public Works Department";
            case GARBAGE -> "Sanitation Department";
            case WATER_LEAKAGE -> "Water Supply Board";
            case STREETLIGHT -> "Electrical / Street Lighting";
            case ILLEGAL_CONSTRUCTION -> "Town Planning & Enforcement";
        };
    }
}

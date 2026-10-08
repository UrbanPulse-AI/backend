package com.urbanpulse.classifier;

import com.urbanpulse.model.Category;
import org.springframework.stereotype.Component;

/**
 * Department routing: maps a complaint {@link Category} to the responsible
 * municipal department via a rule table. This is deliberately rule-based
 * (the category -> department relationship is policy, not something to learn).
 * The learned part is {@link CategoryClassifier}, which infers the category
 * from the free-text description when the citizen doesn't pick one.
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

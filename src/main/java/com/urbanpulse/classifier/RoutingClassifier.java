package com.urbanpulse.classifier;

import org.springframework.stereotype.Component;

/**
 * Routing intent classifier.
 *
 * STUB (skeleton stage): returns "Unassigned" for everything. This is the seam
 * where the real routing logic will live — first a category-to-department lookup,
 * then an ML/NLP intent classifier over free-text complaint descriptions — without
 * changing the callers that depend on it.
 */
@Component
public class RoutingClassifier {

    /**
     * Resolve the municipal department that should own a complaint.
     *
     * @param category complaint category name (may be null while stubbed)
     * @return department name, or "Unassigned" if it cannot be routed yet
     */
    public String routeToDepartment(String category) {
        // TODO(step 4+): replace with category lookup, then a trained classifier.
        return "Unassigned";
    }
}

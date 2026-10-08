package com.urbanpulse.service;

import com.urbanpulse.classifier.Prediction;

/**
 * Raised when a complaint arrives without a category and the classifier isn't
 * confident enough to pick one. Extends {@link IllegalArgumentException} so it
 * is reported as a 400 with a message the form can show to the citizen.
 */
public class CategoryNotInferredException extends IllegalArgumentException {

    public CategoryNotInferredException(Prediction prediction) {
        super(String.format(
                "category is required: it could not be inferred confidently from the description "
                        + "(best guess %s at %.0f%% confidence). Please choose a category.",
                prediction.category(), prediction.confidence() * 100));
    }
}

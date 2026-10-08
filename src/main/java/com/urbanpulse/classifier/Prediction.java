package com.urbanpulse.classifier;

import com.urbanpulse.model.Category;

import java.util.Map;

/**
 * Result of classifying a complaint description.
 *
 * @param category    most probable category
 * @param confidence  posterior probability of that category, in [0,1]
 * @param scores      posterior probability for every category (sums to ~1)
 * @param knownTokens how many words of the description appeared in the training vocabulary;
 *                    0 means the prediction is just the prior and should not be trusted
 */
public record Prediction(Category category, double confidence, Map<Category, Double> scores, int knownTokens) {

    /** Minimum posterior probability for an automatic (no human confirmation) category. */
    public static final double DEFAULT_THRESHOLD = 0.5;

    public boolean isConfident() {
        return knownTokens > 0 && confidence >= DEFAULT_THRESHOLD;
    }
}

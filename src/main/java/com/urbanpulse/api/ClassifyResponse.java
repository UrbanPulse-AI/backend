package com.urbanpulse.api;

import com.urbanpulse.model.Category;

import java.util.Map;

/**
 * Classifier suggestion for a description.
 *
 * @param category   best-guess category
 * @param confidence posterior probability of that category
 * @param confident  whether it's high enough to be applied automatically on submit
 * @param department department that would receive a complaint of that category
 * @param scores     probability for every category, for showing alternatives in the UI
 */
public record ClassifyResponse(Category category, double confidence, boolean confident,
                               String department, Map<Category, Double> scores) {
}

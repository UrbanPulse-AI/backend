package com.urbanpulse.llm;

import com.urbanpulse.model.Category;

import java.util.Optional;

/**
 * A large language model asked to pick a {@link Category} when Naive Bayes is not
 * confident. One implementation ({@link GeminiClassifier}); the interface keeps
 * the rest of the app independent of the vendor and easy to fake in tests.
 */
public interface LlmClassifier {

    /** False when no API key is configured: the app then behaves exactly as without an LLM. */
    boolean isEnabled();

    /** Model name, part of the cache key so a model change never reuses old answers. */
    String model();

    /**
     * The model's category for this complaint text, or empty when the call failed,
     * timed out, was refused by the circuit breaker, or returned anything that is not
     * exactly one valid category. Never throws.
     */
    Optional<Category> classify(String complaintText);
}

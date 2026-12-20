package com.urbanpulse.classifier;

import com.urbanpulse.cache.CacheNames;
import com.urbanpulse.cache.SafeCache;
import com.urbanpulse.llm.LlmClassifier;
import com.urbanpulse.llm.PiiRedactor;
import com.urbanpulse.model.Category;
import org.springframework.stereotype.Component;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.Locale;
import java.util.Optional;

/**
 * Picks a complaint's category in three steps:
 * <pre>
 *   Naive Bayes (free, sub-millisecond)
 *     confident?  -> done (NAIVE_BAYES)
 *     otherwise   -> LLM fallback, if configured (cached by text + model)
 *                      valid answer? -> done (LLM)
 *                      otherwise     -> NONE: the caller asks the citizen to choose
 * </pre>
 * Most complaints never reach the LLM, which keeps cost and latency low.
 * Call it outside any database transaction: the LLM may take up to its timeout.
 */
@Component
public class CategoryResolver {

    /** The outcome. {@code prediction} is always the Naive Bayes result, for its confidence and scores. */
    public record Decision(Prediction prediction, Category category, DecidedBy decidedBy) {

        public boolean isDecided() {
            return decidedBy != DecidedBy.NONE;
        }
    }

    private final CategoryClassifier naiveBayes;
    private final LlmClassifier llm;
    private final SafeCache cache;

    public CategoryResolver(CategoryClassifier naiveBayes, LlmClassifier llm, SafeCache cache) {
        this.naiveBayes = naiveBayes;
        this.llm = llm;
        this.cache = cache;
    }

    public Decision resolve(String description) {
        Prediction prediction = naiveBayes.predict(description);
        if (prediction.isConfident()) {
            return new Decision(prediction, prediction.category(), DecidedBy.NAIVE_BAYES);
        }
        if (llm.isEnabled()) {
            Optional<Category> answer = askLlm(description);
            if (answer.isPresent()) {
                return new Decision(prediction, answer.get(), DecidedBy.LLM);
            }
        }
        return new Decision(prediction, prediction.category(), DecidedBy.NONE);
    }

    private Optional<Category> askLlm(String description) {
        String key = cacheKey(description, llm.model());
        Category cached = cache.getIfPresent(CacheNames.LLM_CATEGORY, key);
        if (cached != null) {
            return Optional.of(cached);
        }
        Optional<Category> answer = llm.classify(description);
        // Only valid answers are cached; a failure is retried on the next request.
        answer.ifPresent(category -> cache.put(CacheNames.LLM_CATEGORY, key, category));
        return answer;
    }

    /**
     * SHA-256 of the normalised text (PII removed, lower case, whitespace collapsed)
     * plus the model name. Hashing keeps complaint text out of the cache keys.
     */
    static String cacheKey(String description, String model) {
        String normalised = PiiRedactor.redact(description).toLowerCase(Locale.ROOT).strip().replaceAll("\\s+", " ");
        try {
            byte[] digest = MessageDigest.getInstance("SHA-256")
                    .digest((model + "\n" + normalised).getBytes(StandardCharsets.UTF_8));
            return model + ":" + HexFormat.of().formatHex(digest);
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 is always available", e);
        }
    }
}

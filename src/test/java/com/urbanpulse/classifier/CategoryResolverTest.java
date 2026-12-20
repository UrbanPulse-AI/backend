package com.urbanpulse.classifier;

import com.github.benmanes.caffeine.cache.Caffeine;
import com.urbanpulse.cache.CacheNames;
import com.urbanpulse.cache.SafeCache;
import com.urbanpulse.cache.UrbanPulseCacheProperties;
import com.urbanpulse.llm.LlmClassifier;
import com.urbanpulse.model.Category;
import org.junit.jupiter.api.Test;
import org.springframework.cache.caffeine.CaffeineCacheManager;

import java.util.Optional;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;

class CategoryResolverTest {

    private static final String CONFIDENT = "Streetlight is not working and the lane is dark at night";
    private static final String VAGUE = "Something is wrong near my house";

    /** Fake LLM: counts calls and gives a fixed answer. */
    private static class FakeLlm implements LlmClassifier {
        final AtomicInteger calls = new AtomicInteger();
        boolean enabled = true;
        Optional<Category> answer = Optional.of(Category.DRAINAGE);
        String model = "model-a";

        @Override
        public boolean isEnabled() {
            return enabled;
        }

        @Override
        public String model() {
            return model;
        }

        @Override
        public Optional<Category> classify(String complaintText) {
            calls.incrementAndGet();
            return answer;
        }
    }

    private final FakeLlm llm = new FakeLlm();
    private final CategoryResolver resolver = new CategoryResolver(new CategoryClassifier(), llm, memoryCache());

    private static SafeCache memoryCache() {
        CaffeineCacheManager manager = new CaffeineCacheManager();
        manager.registerCustomCache(CacheNames.LLM_CATEGORY, Caffeine.newBuilder().build());
        return new SafeCache(manager, new UrbanPulseCacheProperties());
    }

    @Test
    void confidentNaiveBayesNeverCallsTheLlm() {
        CategoryResolver.Decision d = resolver.resolve(CONFIDENT);

        assertThat(d.decidedBy()).isEqualTo(DecidedBy.NAIVE_BAYES);
        assertThat(d.category()).isEqualTo(Category.STREETLIGHT);
        assertThat(llm.calls).hasValue(0);
    }

    @Test
    void unconfidentNaiveBayesFallsBackToTheLlm() {
        CategoryResolver.Decision d = resolver.resolve(VAGUE);

        assertThat(d.decidedBy()).isEqualTo(DecidedBy.LLM);
        assertThat(d.category()).isEqualTo(Category.DRAINAGE);
        assertThat(d.prediction().isConfident()).isFalse();
    }

    @Test
    void llmFailureMeansTheCitizenMustChoose() {
        llm.answer = Optional.empty();

        CategoryResolver.Decision d = resolver.resolve(VAGUE);

        assertThat(d.decidedBy()).isEqualTo(DecidedBy.NONE);
        assertThat(d.isDecided()).isFalse();
    }

    @Test
    void noKeyBehavesExactlyAsBefore() {
        llm.enabled = false;

        CategoryResolver.Decision d = resolver.resolve(VAGUE);

        assertThat(d.decidedBy()).isEqualTo(DecidedBy.NONE);
        assertThat(llm.calls).hasValue(0);
    }

    @Test
    void answersAreCachedByNormalisedTextAndModel() {
        resolver.resolve(VAGUE);
        resolver.resolve("  SOMETHING is   wrong near my HOUSE ");
        assertThat(llm.calls).hasValue(1);

        llm.model = "model-b"; // a different model never reuses the old answer
        resolver.resolve(VAGUE);
        assertThat(llm.calls).hasValue(2);
    }

    @Test
    void failuresAreNotCached() {
        llm.answer = Optional.empty();
        resolver.resolve(VAGUE);
        resolver.resolve(VAGUE);
        assertThat(llm.calls).hasValue(2);
    }

    @Test
    void cacheKeysHoldNoComplaintText() {
        String key = CategoryResolver.cacheKey("Pothole near house of Ravi, call 9876543210", "model-a");
        assertThat(key).startsWith("model-a:").doesNotContain("Ravi").doesNotContain("9876543210").hasSize(8 + 64);
        assertThat(CategoryResolver.cacheKey("call 9876543210", "m")).isEqualTo(CategoryResolver.cacheKey("call 9123456789", "m"));
    }
}

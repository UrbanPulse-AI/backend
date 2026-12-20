package com.urbanpulse.benchmark;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.urbanpulse.classifier.CategoryClassifier;
import com.urbanpulse.classifier.NaiveBayesTextClassifier;
import com.urbanpulse.classifier.Prediction;
import com.urbanpulse.llm.GeminiClassifier;
import com.urbanpulse.llm.LlmProperties;
import com.urbanpulse.model.Category;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

import java.time.Clock;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

/**
 * Accuracy and latency of: Naive Bayes only, LLM only, and the combined flow
 * (Naive Bayes, LLM only when Naive Bayes is not confident), on the held-out set.
 *
 * Not part of {@code mvn test}. Run with:  mvn -Pbenchmark test -Dtest=ClassifierEvaluationBenchmark
 * The LLM rows need a real key:   GEMINI_API_KEY=... mvn -Pbenchmark test -Dtest=ClassifierEvaluationBenchmark
 * Without a key they are reported as "not measured". Writes target/benchmarks/classifier.md.
 */
@Tag("benchmark")
class ClassifierEvaluationBenchmark {

    private static final int NB_REPEATS = 200;

    @Test
    void evaluate() throws Exception {
        List<NaiveBayesTextClassifier.Example> heldout = CategoryClassifier.loadExamples("/classifier/heldout-data.txt");
        CategoryClassifier nb = new CategoryClassifier();
        int n = heldout.size();

        // Naive Bayes only. Warm up the JIT first, then time every prediction NB_REPEATS times.
        for (int i = 0; i < 2_000; i++) {
            nb.predict(heldout.get(i % n).text());
        }
        List<Long> nbNanos = new ArrayList<>();
        int nbCorrect = 0;
        int confident = 0;
        int confidentCorrect = 0;
        for (NaiveBayesTextClassifier.Example e : heldout) {
            Prediction p = null;
            for (int r = 0; r < NB_REPEATS; r++) {
                long t = System.nanoTime();
                p = nb.predict(e.text());
                nbNanos.add(System.nanoTime() - t);
            }
            if (p.category() == e.category()) {
                nbCorrect++;
            }
            if (p.isConfident()) {
                confident++;
                if (p.category() == e.category()) {
                    confidentCorrect++;
                }
            }
        }

        StringBuilder md = new StringBuilder();
        md.append("Held-out examples: ").append(n).append("\n\n");
        md.append("| Flow | Accuracy | p50 latency | p95 latency | Needed the LLM |\n|---|---|---|---|---|\n");
        md.append(String.format(java.util.Locale.ROOT, "| Naive Bayes only (top guess, confident or not) | %d/%d | %s | %s | 0 |\n",
                nbCorrect, n, Percentiles.fmt(Percentiles.ms(nbNanos, 50)), Percentiles.fmt(Percentiles.ms(nbNanos, 95))));
        md.append(String.format(java.util.Locale.ROOT,
                "\nNaive Bayes was confident on %d/%d (%d of those correct); %d/%d were not confident, so the combined flow would send them to the LLM.\n",
                confident, n, confidentCorrect, n - confident, n));
        md.append("Naive Bayes latency: ").append(n * NB_REPEATS).append(" timed predictions after 2000 warm-up ones.\n");

        String key = System.getenv("GEMINI_API_KEY");
        if (key == null || key.isBlank()) {
            md.append("\n| LLM only | not measured | not measured | not measured | |\n");
            md.append("| Combined (NB, then LLM) | not measured | not measured | not measured | ")
                    .append(n - confident).append("/").append(n).append(" |\n");
            md.append("\nLLM rows not measured: GEMINI_API_KEY was not set for this run.\n");
        } else {
            LlmProperties props = new LlmProperties();
            props.getGemini().setApiKey(key);
            String model = System.getenv("GEMINI_MODEL");
            if (model != null && !model.isBlank()) {
                props.getGemini().setModel(model);
            }
            GeminiClassifier llm = new GeminiClassifier(props, new ObjectMapper(), Clock.systemUTC());
            List<Long> llmNanos = new ArrayList<>();
            List<Long> combinedNanos = new ArrayList<>();
            int llmCorrect = 0;
            int llmFailed = 0;
            int combinedCorrect = 0;
            int combinedUndecided = 0;
            for (NaiveBayesTextClassifier.Example e : heldout) {
                long t = System.nanoTime();
                Optional<Category> answer = llm.classify(e.text());
                long llmTime = System.nanoTime() - t;
                llmNanos.add(llmTime);
                if (answer.isEmpty()) {
                    llmFailed++;
                } else if (answer.get() == e.category()) {
                    llmCorrect++;
                }
                // Combined: Naive Bayes time, plus this LLM call only when Naive Bayes was not confident.
                long c0 = System.nanoTime();
                Prediction p = nb.predict(e.text());
                long nbTime = System.nanoTime() - c0;
                if (p.isConfident()) {
                    combinedNanos.add(nbTime);
                    if (p.category() == e.category()) {
                        combinedCorrect++;
                    }
                } else {
                    combinedNanos.add(nbTime + llmTime);
                    if (answer.isEmpty()) {
                        combinedUndecided++;
                    } else if (answer.get() == e.category()) {
                        combinedCorrect++;
                    }
                }
            }
            md.append(String.format(java.util.Locale.ROOT, "| LLM only (%s) | %d/%d (%d failed calls) | %s | %s | %d/%d |\n",
                    llm.model(), llmCorrect, n, llmFailed,
                    Percentiles.fmt(Percentiles.ms(llmNanos, 50)), Percentiles.fmt(Percentiles.ms(llmNanos, 95)), n, n));
            md.append(String.format(java.util.Locale.ROOT, "| Combined (NB, then LLM) | %d/%d (%d left to the citizen) | %s | %s | %d/%d |\n",
                    combinedCorrect, n, combinedUndecided,
                    Percentiles.fmt(Percentiles.ms(combinedNanos, 50)), Percentiles.fmt(Percentiles.ms(combinedNanos, 95)),
                    n - confident, n));
            md.append("\nLLM latency: one real call per example, network included.\n");
        }
        md.append("\nMachine: ").append(Percentiles.machine()).append("\n");
        Percentiles.write("classifier.md", md.toString());
    }
}

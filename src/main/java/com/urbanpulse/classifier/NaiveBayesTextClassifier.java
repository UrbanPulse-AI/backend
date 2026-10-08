package com.urbanpulse.classifier;

import com.urbanpulse.model.Category;

import java.util.EnumMap;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Multinomial Naive Bayes text classifier with Laplace (add-one) smoothing.
 *
 * For a description with tokens w1..wn it scores each category c as
 * {@code log P(c) + sum_i log P(wi | c)}, where
 * {@code P(w | c) = (count(w, c) + 1) / (totalWords(c) + |vocabulary|)},
 * then converts the log-scores to posterior probabilities with a softmax
 * (subtracting the max first for numerical stability). Words never seen in
 * training are ignored rather than penalised.
 *
 * Chosen over a heavier model because the seed dataset is small, training is
 * instant, and every prediction is explainable from word counts.
 */
public class NaiveBayesTextClassifier {

    /** One labelled training example. */
    public record Example(Category category, String text) {
    }

    private final Map<Category, Integer> docCounts = new EnumMap<>(Category.class);
    private final Map<Category, Map<String, Integer>> wordCounts = new EnumMap<>(Category.class);
    private final Map<Category, Integer> totalWords = new EnumMap<>(Category.class);
    private final Set<String> vocabulary = new HashSet<>();
    private int totalDocs;

    public NaiveBayesTextClassifier(List<Example> examples) {
        if (examples == null || examples.isEmpty()) {
            throw new IllegalArgumentException("training set must not be empty");
        }
        for (Category c : Category.values()) {
            docCounts.put(c, 0);
            wordCounts.put(c, new HashMap<>());
            totalWords.put(c, 0);
        }
        for (Example e : examples) {
            docCounts.merge(e.category(), 1, Integer::sum);
            totalDocs++;
            for (String token : TextTokenizer.tokenize(e.text())) {
                wordCounts.get(e.category()).merge(token, 1, Integer::sum);
                totalWords.merge(e.category(), 1, Integer::sum);
                vocabulary.add(token);
            }
        }
    }

    public Prediction predict(String text) {
        List<String> tokens = TextTokenizer.tokenize(text).stream()
                .filter(vocabulary::contains)
                .toList();

        Map<Category, Double> logScores = new EnumMap<>(Category.class);
        double max = Double.NEGATIVE_INFINITY;
        for (Category c : Category.values()) {
            // Smoothed prior so a category with zero examples doesn't give log(0).
            double score = Math.log((docCounts.get(c) + 1.0) / (totalDocs + Category.values().length));
            double denominator = totalWords.get(c) + vocabulary.size();
            Map<String, Integer> counts = wordCounts.get(c);
            for (String token : tokens) {
                score += Math.log((counts.getOrDefault(token, 0) + 1.0) / denominator);
            }
            logScores.put(c, score);
            max = Math.max(max, score);
        }

        double sum = 0;
        Map<Category, Double> posterior = new EnumMap<>(Category.class);
        for (Category c : Category.values()) {
            double p = Math.exp(logScores.get(c) - max);
            posterior.put(c, p);
            sum += p;
        }
        Category best = null;
        for (Category c : Category.values()) {
            double p = posterior.get(c) / sum;
            posterior.put(c, p);
            if (best == null || p > posterior.get(best)) {
                best = c;
            }
        }
        return new Prediction(best, posterior.get(best), posterior, tokens.size());
    }
}

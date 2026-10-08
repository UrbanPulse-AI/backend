package com.urbanpulse.classifier;

import com.urbanpulse.model.Category;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Plain unit tests (no Spring context) for the category classifier, including
 * an evaluation on a held-out set that is never used for training.
 *
 * Caveat: the seed and held-out sets are small and hand-written in one style,
 * so this accuracy is optimistic. Treat it as a regression guard, not a claim
 * about real-world accuracy — that needs real labelled complaints.
 */
class CategoryClassifierTest {

    private final CategoryClassifier classifier = new CategoryClassifier();

    @Test
    void heldOutAccuracyStaysAboveFloor() {
        List<NaiveBayesTextClassifier.Example> heldOut =
                CategoryClassifier.loadExamples("/classifier/heldout-data.txt");

        Map<Category, int[]> perClass = new EnumMap<>(Category.class); // [correct, total]
        List<String> misses = new ArrayList<>();
        int correct = 0;
        for (NaiveBayesTextClassifier.Example e : heldOut) {
            Prediction p = classifier.predict(e.text());
            int[] counts = perClass.computeIfAbsent(e.category(), k -> new int[2]);
            counts[1]++;
            if (p.category() == e.category()) {
                counts[0]++;
                correct++;
            } else {
                misses.add(String.format("  expected %s, got %s (%.2f): %s",
                        e.category(), p.category(), p.confidence(), e.text()));
            }
        }
        double accuracy = (double) correct / heldOut.size();

        System.out.printf("HELD-OUT ACCURACY: %d/%d = %.1f%%%n", correct, heldOut.size(), accuracy * 100);
        perClass.forEach((c, v) -> System.out.printf("  %-22s %d/%d%n", c, v[0], v[1]));
        misses.forEach(System.out::println);

        assertThat(heldOut).hasSizeGreaterThanOrEqualTo(30);
        assertThat(accuracy).as("held-out accuracy; misses:%n%s", misses).isGreaterThanOrEqualTo(0.85);
    }

    @Test
    void clearComplaintsAreClassifiedConfidently() {
        Prediction p = classifier.predict("Huge pothole on the main road, my bike nearly fell");

        assertThat(p.category()).isEqualTo(Category.POTHOLE);
        assertThat(p.isConfident()).isTrue();
    }

    @Test
    void scoresFormAProbabilityDistribution() {
        Prediction p = classifier.predict("water pipe leaking on the road");

        double sum = p.scores().values().stream().mapToDouble(Double::doubleValue).sum();
        assertThat(sum).isCloseTo(1.0, org.assertj.core.data.Offset.offset(1e-9));
        assertThat(p.scores()).hasSize(Category.values().length);
        assertThat(p.confidence()).isEqualTo(p.scores().get(p.category()));
    }

    @Test
    void textWithNoKnownWordsIsNeverConfident() {
        Prediction p = classifier.predict("xyzzy plugh qwerty");

        assertThat(p.knownTokens()).isZero();
        assertThat(p.isConfident()).isFalse();
    }

    @Test
    void blankAndNullTextAreNotConfident() {
        assertThat(classifier.predict("").isConfident()).isFalse();
        assertThat(classifier.predict(null).isConfident()).isFalse();
    }

    /** Not an assertion: prints how the model handles genuinely ambiguous reports, to document its limits. */
    @Test
    void probeAmbiguousCases() {
        String[] ambiguous = {
                "Garbage is blocking the drain and causing waterlogging",
                "Water leaking from the drain pipe",
                "Pothole filled with sewage water",
                "Light pole fell and broke the water pipe",
                "Illegal construction debris dumped on the road",
                "Something is wrong near my house"
        };
        for (String text : ambiguous) {
            Prediction p = classifier.predict(text);
            System.out.printf("PROBE %-62s -> %-22s %.2f known=%d confident=%b%n",
                    text, p.category(), p.confidence(), p.knownTokens(), p.isConfident());
        }
    }
}

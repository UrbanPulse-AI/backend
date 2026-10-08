package com.urbanpulse.classifier;

import com.urbanpulse.model.Category;
import org.springframework.stereotype.Component;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;

/**
 * Predicts a complaint's {@link Category} from its free-text description.
 *
 * Trains a {@link NaiveBayesTextClassifier} at startup from the labelled seed
 * set in {@code classifier/training-data.txt} (format {@code CATEGORY|text}).
 * Improving accuracy is a data task: append more real labelled complaints to
 * that file and restart — no code change needed.
 */
@Component
public class CategoryClassifier {

    static final String TRAINING_RESOURCE = "/classifier/training-data.txt";

    private final NaiveBayesTextClassifier model;

    public CategoryClassifier() {
        this.model = new NaiveBayesTextClassifier(loadExamples(TRAINING_RESOURCE));
    }

    public Prediction predict(String description) {
        return model.predict(description);
    }

    /** Parses a {@code CATEGORY|text} resource; '#' comments and blank lines are skipped. */
    public static List<NaiveBayesTextClassifier.Example> loadExamples(String resourcePath) {
        List<NaiveBayesTextClassifier.Example> examples = new ArrayList<>();
        try (InputStream in = CategoryClassifier.class.getResourceAsStream(resourcePath)) {
            if (in == null) {
                throw new IllegalStateException("Classifier data not found on classpath: " + resourcePath);
            }
            BufferedReader reader = new BufferedReader(new InputStreamReader(in, StandardCharsets.UTF_8));
            String line;
            int lineNo = 0;
            while ((line = reader.readLine()) != null) {
                lineNo++;
                line = line.strip();
                if (line.isEmpty() || line.startsWith("#")) {
                    continue;
                }
                int sep = line.indexOf('|');
                if (sep < 0) {
                    throw new IllegalStateException(resourcePath + ":" + lineNo + " expected CATEGORY|text");
                }
                Category category = Category.valueOf(line.substring(0, sep).strip());
                examples.add(new NaiveBayesTextClassifier.Example(category, line.substring(sep + 1).strip()));
            }
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
        return examples;
    }
}

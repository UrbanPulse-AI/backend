package com.urbanpulse.classifier;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/**
 * Turns free text into normalised tokens: lower-cased words (any script),
 * stop-words removed, with light suffix stripping so "potholes"/"pothole" and
 * "leaking"/"leaks"/"leak" collapse together. Deliberately simple and
 * dependency-free; includes common Hinglish function words since citizens
 * often write in a Hindi/English mix.
 */
final class TextTokenizer {

    private static final Set<String> STOP_WORDS = Set.of(
            // English
            "a", "an", "the", "is", "are", "was", "were", "be", "been", "to", "of", "in", "on", "at", "by",
            "for", "with", "and", "or", "but", "it", "its", "this", "that", "these", "those", "there",
            "has", "have", "had", "not", "no", "we", "our", "my", "me", "i", "you", "your", "they", "them",
            "from", "as", "so", "please", "very", "near", "since", "also", "can", "will", "being",
            "into", "than", "then", "too", "all", "any", "some", "every", "much", "many",
            // Hinglish function words
            "hai", "hain", "ho", "hua", "hui", "hue", "ka", "ki", "ke", "ko", "mein", "se", "par",
            "pe", "aur", "bahut", "kai", "raha", "rahi", "rahe", "gaya", "gayi", "gaye", "nahi", "karo",
            "karwao", "jisse", "ye", "yeh", "wo", "woh", "bhi", "tak");

    private TextTokenizer() {
    }

    static List<String> tokenize(String text) {
        List<String> tokens = new ArrayList<>();
        if (text == null) {
            return tokens;
        }
        for (String raw : text.toLowerCase(Locale.ROOT).split("[^\\p{L}]+")) {
            if (raw.length() < 2 || STOP_WORDS.contains(raw)) {
                continue;
            }
            tokens.add(stem(raw));
        }
        return tokens;
    }

    private static String stem(String w) {
        if (w.length() > 5 && w.endsWith("ing")) {
            return w.substring(0, w.length() - 3);
        }
        if (w.length() > 5 && w.endsWith("ed")) {
            return w.substring(0, w.length() - 2);
        }
        if (w.length() > 3 && w.endsWith("s") && !w.endsWith("ss")) {
            return w.substring(0, w.length() - 1);
        }
        return w;
    }
}

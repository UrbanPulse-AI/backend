package com.urbanpulse.classifier;

/** Which step picked the category. */
public enum DecidedBy {
    /** Naive Bayes was confident on its own (the usual case). */
    NAIVE_BAYES,
    /** Naive Bayes was not confident and the LLM fallback answered. */
    LLM,
    /** Neither was confident or available: the citizen has to choose. */
    NONE
}

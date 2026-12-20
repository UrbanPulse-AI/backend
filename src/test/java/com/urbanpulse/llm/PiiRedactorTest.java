package com.urbanpulse.llm;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class PiiRedactorTest {

    @Test
    void removesEmailsAndPhoneNumbers() {
        String text = "Pothole outside house 42, call me on +91 98765 43210 or 9876543210, "
                + "or mail ravi.kumar@example.co.in";

        String redacted = PiiRedactor.redact(text);

        assertThat(redacted).doesNotContain("98765").doesNotContain("9876543210").doesNotContain("ravi.kumar");
        assertThat(redacted).contains("[phone]").contains("[email]");
        assertThat(redacted).contains("house 42"); // short numbers stay: they help locate the problem
    }

    @Test
    void keepsDatesCountsAndOrdinaryText() {
        assertThat(PiiRedactor.redact("Garbage not picked for 3 days since 12-11-2026"))
                .isEqualTo("Garbage not picked for 3 days since 12-11-2026");
        assertThat(PiiRedactor.redact(null)).isEmpty();
    }
}

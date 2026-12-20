package com.urbanpulse.llm;

import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Removes e-mail addresses and phone numbers from complaint text before it leaves
 * the server. The category never depends on them, so the model does not need them.
 */
public final class PiiRedactor {

    private static final Pattern EMAIL = Pattern.compile("[A-Za-z0-9._%+-]+@[A-Za-z0-9.-]+\\.[A-Za-z]{2,}");
    /** A run of digits with optional +, spaces, dots, dashes or brackets between them. */
    private static final Pattern PHONE_LIKE = Pattern.compile("\\+?\\(?\\d[\\d\\s().-]{6,}\\d");
    /** Fewer digits than this is a house number, a date or a count, not a phone number. */
    private static final int MIN_PHONE_DIGITS = 8;
    /** dd-mm-yyyy style dates also have 8 digits; they are not phone numbers. */
    private static final Pattern DATE = Pattern.compile("\\d{1,2}[-/.]\\d{1,2}[-/.]\\d{2,4}");

    private PiiRedactor() {
    }

    public static String redact(String text) {
        if (text == null) {
            return "";
        }
        String noEmails = EMAIL.matcher(text).replaceAll("[email]");
        Matcher m = PHONE_LIKE.matcher(noEmails);
        StringBuilder out = new StringBuilder();
        while (m.find()) {
            String match = m.group();
            long digits = match.chars().filter(Character::isDigit).count();
            boolean phone = digits >= MIN_PHONE_DIGITS && !DATE.matcher(match.strip()).matches();
            m.appendReplacement(out, phone ? "[phone]" : Matcher.quoteReplacement(match));
        }
        m.appendTail(out);
        return out.toString();
    }
}

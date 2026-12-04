package com.urbanpulse.model;

import java.security.SecureRandom;
import java.util.Locale;
import java.util.regex.Pattern;

/**
 * Ticket ids like {@code UP-7K3M9QX2}: "UP-" and 8 characters from an alphabet
 * without look-alikes (no 0/O, 1/I/L, U), so they are easy to read out over the
 * phone. 30^8 (about 6.6e11) values make guessing someone else's ticket impractical.
 */
public final class TicketIds {

    static final String ALPHABET = "23456789ABCDEFGHJKMNPQRSTVWXYZ";
    private static final Pattern FORMAT = Pattern.compile("UP-[" + ALPHABET + "]{8}|UP-\\d{8}");
    private static final SecureRandom RANDOM = new SecureRandom();

    private TicketIds() {
    }

    public static String next() {
        StringBuilder sb = new StringBuilder("UP-");
        for (int i = 0; i < 8; i++) {
            sb.append(ALPHABET.charAt(RANDOM.nextInt(ALPHABET.length())));
        }
        return sb.toString();
    }

    /** Upper-cases and trims what a citizen typed; returns null if it cannot be a ticket id. */
    public static String normalize(String raw) {
        if (raw == null) {
            return null;
        }
        String t = raw.trim().toUpperCase(Locale.ROOT).replace(' ', '-');
        if (!t.startsWith("UP-")) {
            t = "UP-" + t;
        }
        return FORMAT.matcher(t).matches() ? t : null;
    }
}

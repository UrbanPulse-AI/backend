package com.urbanpulse.tracing;

import org.slf4j.MDC;

import java.util.UUID;
import java.util.function.Supplier;
import java.util.regex.Pattern;

/**
 * One id per request (or per background job run), carried in the SLF4J MDC so
 * every log line written while handling it can be grepped together.
 *
 * Clients may send their own id in {@value #HEADER}; it is accepted only if it is
 * 1-64 characters of {@code [A-Za-z0-9-]}, so a caller cannot inject newlines or
 * fake log fields. Anything else is replaced with a fresh UUID.
 */
public final class CorrelationId {

    public static final String HEADER = "X-Correlation-ID";
    public static final String MDC_KEY = "correlationId";

    private static final Pattern VALID = Pattern.compile("[A-Za-z0-9-]{1,64}");

    private CorrelationId() {
    }

    public static boolean isValid(String candidate) {
        return candidate != null && VALID.matcher(candidate).matches();
    }

    /** The caller's id if it is safe to log, otherwise a new UUID. */
    public static String acceptOrGenerate(String candidate) {
        return isValid(candidate) ? candidate : UUID.randomUUID().toString();
    }

    /** The id of the work running on this thread, or null outside a request or job. */
    public static String current() {
        return MDC.get(MDC_KEY);
    }

    /** Runs {@code work} with its own id (prefix + UUID), for scheduled jobs that have no request. */
    public static <T> T runWithNew(String prefix, Supplier<T> work) {
        String previous = MDC.get(MDC_KEY);
        MDC.put(MDC_KEY, prefix + "-" + UUID.randomUUID());
        try {
            return work.get();
        } finally {
            if (previous == null) {
                MDC.remove(MDC_KEY);
            } else {
                MDC.put(MDC_KEY, previous);
            }
        }
    }
}

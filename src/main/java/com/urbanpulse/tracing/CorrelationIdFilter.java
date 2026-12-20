package com.urbanpulse.tracing;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.slf4j.MDC;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;
import java.util.regex.Pattern;

/**
 * First filter of every request (registered ahead of Spring Security in
 * {@link TracingConfig}), so even a 401 or 403 is logged with an id.
 *
 * <ol>
 *   <li>take {@value CorrelationId#HEADER} from the request if valid, else make a UUID;</li>
 *   <li>put it in the MDC and in the response header;</li>
 *   <li>after the request: log method, path, status and duration once, then clear the MDC.</li>
 * </ol>
 * The access log never contains bodies, query strings, tokens or full ticket ids:
 * ticket ids in the path are masked, because a ticket id lets anyone give feedback.
 */
public class CorrelationIdFilter extends OncePerRequestFilter {

    private static final Logger accessLog = LoggerFactory.getLogger("com.urbanpulse.access");
    private static final Pattern TICKET_ID = Pattern.compile("(?i)UP-[A-Z0-9]+");

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        String id = CorrelationId.acceptOrGenerate(request.getHeader(CorrelationId.HEADER));
        long start = System.nanoTime();
        MDC.put(CorrelationId.MDC_KEY, id);
        // Set before the chain runs: once the body is written, headers can no longer be added.
        response.setHeader(CorrelationId.HEADER, id);
        try {
            chain.doFilter(request, response);
        } finally {
            long ms = (System.nanoTime() - start) / 1_000_000;
            accessLog.info("{} {} -> {} in {} ms", request.getMethod(), maskedPath(request.getRequestURI()),
                    response.getStatus(), ms);
            MDC.remove(CorrelationId.MDC_KEY);
        }
    }

    /** {@code /api/public/tickets/UP-7K3M9QX2/feedback} becomes {@code /api/public/tickets/UP-***}{@code /feedback}. */
    static String maskedPath(String uri) {
        return uri == null ? "" : TICKET_ID.matcher(uri).replaceAll("UP-***");
    }
}

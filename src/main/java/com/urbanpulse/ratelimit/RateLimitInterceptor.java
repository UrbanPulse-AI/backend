package com.urbanpulse.ratelimit;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.urbanpulse.security.AccessScope;
import com.urbanpulse.tracing.CorrelationId;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.web.servlet.HandlerInterceptor;

import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * 429 Too Many Requests on every POST that writes or can trigger a paid LLM call:
 * <ul>
 *   <li>classify: {@code /api/classify}</li>
 *   <li>file: {@code /api/complaints}, {@code /api/public/complaints}</li>
 *   <li>write: feedback and photo uploads</li>
 *   <li>login: {@code /api/auth/login}, always per IP (the caller is not logged in yet)</li>
 * </ul>
 *
 * The client is the logged-in user name, or the IP address for anonymous callers.
 * The address is the TCP connection's, so a spoofed X-Forwarded-For header does
 * not give anyone a fresh bucket. Behind a reverse proxy, set
 * {@code FORWARD_HEADERS_STRATEGY=native}: Tomcat then takes the client address
 * from X-Forwarded-For, but only when the request comes from a trusted
 * (private-network) proxy address.
 */
public class RateLimitInterceptor implements HandlerInterceptor {

    private static final Logger log = LoggerFactory.getLogger(RateLimitInterceptor.class);

    private final RateLimiter limiter;
    private final RateLimitProperties props;
    private final AccessScope scope;
    private final ObjectMapper mapper;

    public RateLimitInterceptor(RateLimiter limiter, RateLimitProperties props, AccessScope scope, ObjectMapper mapper) {
        this.limiter = limiter;
        this.props = props;
        this.scope = scope;
        this.mapper = mapper;
    }

    @Override
    public boolean preHandle(HttpServletRequest request, HttpServletResponse response, Object handler) throws Exception {
        if (!props.isEnabled() || !"POST".equals(request.getMethod())) {
            return true;
        }
        String path = request.getRequestURI().substring(request.getContextPath().length());
        String group;
        int perMinute;
        if (path.equals("/api/classify")) {
            group = "classify";
            perMinute = props.getClassifyPerMinute();
        } else if (path.equals("/api/complaints") || path.equals("/api/public/complaints")) {
            group = "file";
            perMinute = props.getComplaintsPerMinute();
        } else if (path.endsWith("/feedback") || path.endsWith("/images")) {
            group = "write";
            perMinute = props.getWritesPerMinute();
        } else if (path.equals("/api/auth/login")) {
            group = "login";
            perMinute = props.getLoginPerMinute();
        } else {
            return true;
        }
        String user = group.equals("login") ? null : scope.username();
        String client = user != null ? "user:" + user : "ip:" + request.getRemoteAddr();
        long retryAfter = limiter.tryAcquire(group + "|" + client, perMinute);
        if (retryAfter == 0) {
            return true;
        }
        log.info("Rate limited {} for {} ({} per minute)", group, user != null ? "a logged-in user" : "an anonymous client",
                perMinute);
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("status", 429);
        body.put("error", HttpStatus.TOO_MANY_REQUESTS.getReasonPhrase());
        body.put("message", "Too many requests. Try again in " + retryAfter + " s.");
        body.put("timestamp", Instant.now().toString());
        body.put("correlationId", CorrelationId.current());
        response.setStatus(429);
        response.setHeader(HttpHeaders.RETRY_AFTER, String.valueOf(retryAfter));
        response.setContentType(MediaType.APPLICATION_JSON_VALUE);
        mapper.writeValue(response.getOutputStream(), body);
        return false;
    }
}

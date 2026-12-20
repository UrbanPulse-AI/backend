package com.urbanpulse.api;

import com.urbanpulse.tracing.CorrelationId;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Configuration;
import org.springframework.web.servlet.config.annotation.CorsRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

/**
 * Lets the browser-based frontends (map dashboard, complaint form, admin UI)
 * call this API from a different origin, e.g. a Vite/React dev server on :5173.
 *
 * Allowed origins come from {@code urbanpulse.cors.allowed-origins}
 * (comma-separated; override with the CORS_ALLOWED_ORIGINS env var).
 */
@Configuration
public class CorsConfig implements WebMvcConfigurer {

    private final String[] allowedOrigins;

    public CorsConfig(@Value("${urbanpulse.cors.allowed-origins}") String[] allowedOrigins) {
        this.allowedOrigins = allowedOrigins;
    }

    @Override
    public void addCorsMappings(CorsRegistry registry) {
        registry.addMapping("/api/**")
                .allowedOrigins(allowedOrigins)
                .allowedMethods("GET", "POST", "PATCH", "OPTIONS")
                .allowedHeaders("*")
                // Lets browser code read the id and show it next to an error.
                .exposedHeaders(CorrelationId.HEADER);
    }
}

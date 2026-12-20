package com.urbanpulse.ratelimit;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.urbanpulse.security.AccessScope;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.web.servlet.config.annotation.InterceptorRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

/** An MVC interceptor runs after Spring Security, so it knows who is logged in. */
@Configuration
@EnableConfigurationProperties(RateLimitProperties.class)
public class RateLimitConfig implements WebMvcConfigurer {

    private final RateLimitInterceptor interceptor;

    public RateLimitConfig(RateLimitProperties props, AccessScope scope, ObjectMapper mapper) {
        this.interceptor = new RateLimitInterceptor(new RateLimiter(System::nanoTime), props, scope, mapper);
    }

    @Override
    public void addInterceptors(InterceptorRegistry registry) {
        registry.addInterceptor(interceptor).addPathPatterns("/api/classify", "/api/complaints", "/api/public/complaints");
    }
}

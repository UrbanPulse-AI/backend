package com.urbanpulse.ratelimit;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.urbanpulse.security.AccessScope;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.data.redis.connection.RedisConnectionFactory;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.web.servlet.config.annotation.InterceptorRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

/** An MVC interceptor runs after Spring Security, so it knows who is logged in. */
@Configuration
@EnableConfigurationProperties(RateLimitProperties.class)
public class RateLimitConfig implements WebMvcConfigurer {

    private final RateLimitInterceptor interceptor;

    public RateLimitConfig(RateLimitProperties props, AccessScope scope, ObjectMapper mapper,
                           ObjectProvider<RedisConnectionFactory> redis) {
        LocalRateLimiter local = new LocalRateLimiter(System::nanoTime);
        RateLimiter limiter = props.getStore() == RateLimitProperties.Store.REDIS
                ? new RedisRateLimiter(new StringRedisTemplate(redis.getObject()), local)
                : local;
        this.interceptor = new RateLimitInterceptor(limiter, props, scope, mapper);
    }

    @Override
    public void addInterceptors(InterceptorRegistry registry) {
        registry.addInterceptor(interceptor).addPathPatterns("/api/classify", "/api/complaints", "/api/public/complaints",
                "/api/public/tickets/*/feedback", "/api/public/tickets/*/images", "/api/complaints/*/images",
                "/api/auth/login");
    }
}

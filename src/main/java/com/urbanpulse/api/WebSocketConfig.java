package com.urbanpulse.api;

import com.urbanpulse.security.JwtTokenService;
import com.urbanpulse.security.JwtUserAuthenticationConverter;
import com.urbanpulse.security.StompAuthChannelInterceptor;
import com.urbanpulse.security.UrbanPulseSecurityProperties;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Configuration;
import org.springframework.messaging.simp.config.ChannelRegistration;
import org.springframework.messaging.simp.config.MessageBrokerRegistry;
import org.springframework.web.socket.config.annotation.EnableWebSocketMessageBroker;
import org.springframework.web.socket.config.annotation.StompEndpointRegistry;
import org.springframework.web.socket.config.annotation.WebSocketMessageBrokerConfigurer;

import java.util.Locale;

/**
 * STOMP-over-WebSocket for live dashboard updates.
 *
 * Clients connect to {@code ws://<host>:8080/ws}. Every event goes to the
 * city-wide {@code /topic/complaints} and to the owning department's
 * {@code /topic/departments/<slug>} (for example
 * {@code /topic/departments/public-works-department}). With login enabled the
 * CONNECT frame needs a bearer token and officials may only use their own
 * department topic. Uses the in-memory simple broker (one backend instance).
 */
@Configuration
@EnableWebSocketMessageBroker
public class WebSocketConfig implements WebSocketMessageBrokerConfigurer {

    /** Topic that carries every {@link com.urbanpulse.service.ComplaintEvent}. */
    public static final String COMPLAINTS_TOPIC = "/topic/complaints";
    /** Prefix of the per-department topics. */
    public static final String DEPARTMENT_TOPIC_PREFIX = "/topic/departments/";

    private final String[] allowedOrigins;
    private final StompAuthChannelInterceptor authInterceptor;

    public WebSocketConfig(@Value("${urbanpulse.cors.allowed-origins}") String[] allowedOrigins,
                           UrbanPulseSecurityProperties props, JwtTokenService tokens,
                           JwtUserAuthenticationConverter users) {
        this.allowedOrigins = allowedOrigins;
        this.authInterceptor = new StompAuthChannelInterceptor(props, tokens, users);
    }

    /** The live topic for one department, e.g. "Public Works Department" -> /topic/departments/public-works-department. */
    public static String departmentTopic(String department) {
        String slug = department.toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9]+", "-").replaceAll("(^-|-$)", "");
        return DEPARTMENT_TOPIC_PREFIX + slug;
    }

    @Override
    public void configureMessageBroker(MessageBrokerRegistry registry) {
        registry.enableSimpleBroker("/topic");
        registry.setApplicationDestinationPrefixes("/app");
    }

    @Override
    public void registerStompEndpoints(StompEndpointRegistry registry) {
        registry.addEndpoint("/ws").setAllowedOrigins(allowedOrigins);
    }

    @Override
    public void configureClientInboundChannel(ChannelRegistration registration) {
        registration.interceptors(authInterceptor);
    }
}

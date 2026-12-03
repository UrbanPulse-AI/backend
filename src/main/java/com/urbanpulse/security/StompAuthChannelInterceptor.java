package com.urbanpulse.security;

import com.urbanpulse.api.WebSocketConfig;
import org.springframework.messaging.Message;
import org.springframework.messaging.MessageChannel;
import org.springframework.messaging.MessageDeliveryException;
import org.springframework.messaging.simp.stomp.StompCommand;
import org.springframework.messaging.simp.stomp.StompHeaderAccessor;
import org.springframework.messaging.support.ChannelInterceptor;
import org.springframework.messaging.support.MessageHeaderAccessor;
import org.springframework.security.core.Authentication;
import org.springframework.security.oauth2.jwt.JwtException;

/**
 * Secures the live feed when login is enabled.
 *
 * <ul>
 *   <li>CONNECT must carry {@code Authorization: Bearer <token>} (browsers cannot
 *       send headers on the WebSocket handshake, but STOMP frames can carry them).</li>
 *   <li>An OFFICIAL may subscribe only to their own department's topic
 *       ({@link WebSocketConfig#departmentTopic(String)}); the city-wide
 *       {@code /topic/complaints} is for citizens and auditors.</li>
 * </ul>
 * With login disabled every frame is allowed, as before.
 */
public class StompAuthChannelInterceptor implements ChannelInterceptor {

    private final UrbanPulseSecurityProperties props;
    private final JwtTokenService tokens;
    private final JwtUserAuthenticationConverter users;

    public StompAuthChannelInterceptor(UrbanPulseSecurityProperties props, JwtTokenService tokens,
                                       JwtUserAuthenticationConverter users) {
        this.props = props;
        this.tokens = tokens;
        this.users = users;
    }

    @Override
    public Message<?> preSend(Message<?> message, MessageChannel channel) {
        if (!props.isEnabled()) {
            return message;
        }
        StompHeaderAccessor accessor = MessageHeaderAccessor.getAccessor(message, StompHeaderAccessor.class);
        if (accessor == null || accessor.getCommand() == null) {
            return message;
        }
        if (accessor.getCommand() == StompCommand.CONNECT) {
            accessor.setUser(authenticate(accessor.getFirstNativeHeader("Authorization")));
        } else if (accessor.getCommand() == StompCommand.SUBSCRIBE) {
            checkSubscription(accessor);
        }
        return message;
    }

    private Authentication authenticate(String header) {
        if (header == null || !header.regionMatches(true, 0, "Bearer ", 0, 7)) {
            throw new MessageDeliveryException("Authentication required: send 'Authorization: Bearer <token>' on CONNECT");
        }
        try {
            return users.toAuthentication(tokens.decode(header.substring(7).trim()).getSubject());
        } catch (JwtException | org.springframework.security.core.AuthenticationException e) {
            throw new MessageDeliveryException("Invalid or expired token");
        }
    }

    private void checkSubscription(StompHeaderAccessor accessor) {
        if (!(accessor.getUser() instanceof Authentication auth)) {
            throw new MessageDeliveryException("Not connected");
        }
        boolean official = auth.getAuthorities().stream().anyMatch(a -> a.getAuthority().equals("ROLE_OFFICIAL"));
        if (!official) {
            return;
        }
        String department = auth.getPrincipal() instanceof UrbanPulseUser u ? u.getDepartment() : null;
        String destination = accessor.getDestination();
        if (department == null || destination == null || !destination.equals(WebSocketConfig.departmentTopic(department))) {
            throw new MessageDeliveryException("Officials may only subscribe to their own department's topic");
        }
    }
}

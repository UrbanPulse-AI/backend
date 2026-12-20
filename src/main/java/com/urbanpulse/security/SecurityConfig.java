package com.urbanpulse.security;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.urbanpulse.tracing.CorrelationId;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.security.config.Customizer;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configurers.AbstractHttpConfigurer;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.core.userdetails.UserDetailsService;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.web.AuthenticationEntryPoint;
import org.springframework.security.web.SecurityFilterChain;

import java.io.IOException;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Role-based access: CITIZEN, OFFICIAL, AUDITOR, with JWT bearer tokens
 * ({@code POST /api/auth/login}) or HTTP Basic.
 *
 * Off by default ({@code urbanpulse.security.enabled=false}): every request is
 * allowed. When on:
 * <ul>
 *   <li>anyone, logged in or not, can use the public portal API under
 *       {@code /api/public/**} (file a complaint and get a ticket id, track it,
 *       add photos, give feedback, read the department directory and the public
 *       map) and preview classification;</li>
 *   <li>any logged-in user can file complaints, preview classification, and read
 *       complaints, history and guidance;</li>
 *   <li>only OFFICIAL can change a status or trigger escalation;</li>
 *   <li>only OFFICIAL and AUDITOR can read stats, overdue, escalated and clusters;</li>
 *   <li>an OFFICIAL only sees and acts on their own department's complaints
 *       (enforced in the service layer via {@link AccessScope}).</li>
 * </ul>
 *
 * The WebSocket handshake at /ws is open, but the STOMP CONNECT frame must carry
 * a bearer token and an OFFICIAL may only subscribe to their own department's
 * topic (see {@link StompAuthChannelInterceptor}).
 *
 * Known limits: users come from configuration (no self-registration); CSRF
 * protection is off because the API is stateless token/Basic auth (do not add
 * cookie sessions without turning it back on). Rate limiting of filing and
 * classifying is in {@link com.urbanpulse.ratelimit.RateLimitInterceptor}.
 */
@Configuration
@EnableConfigurationProperties(UrbanPulseSecurityProperties.class)
public class SecurityConfig {

    @Bean
    PasswordEncoder passwordEncoder() {
        return new BCryptPasswordEncoder();
    }

    @Bean
    UserDetailsService userDetailsService(UrbanPulseSecurityProperties props, PasswordEncoder encoder) {
        return new ConfiguredUserDetailsService(props.getUsers(), encoder);
    }

    @Bean
    JwtUserAuthenticationConverter jwtUserAuthenticationConverter(UserDetailsService users) {
        return new JwtUserAuthenticationConverter(users);
    }

    @Bean
    SecurityFilterChain securityFilterChain(HttpSecurity http, UrbanPulseSecurityProperties props,
                                            ObjectMapper mapper, JwtTokenService tokens,
                                            JwtUserAuthenticationConverter jwtConverter) throws Exception {
        http.csrf(AbstractHttpConfigurer::disable)
                .cors(Customizer.withDefaults())
                .sessionManagement(s -> s.sessionCreationPolicy(SessionCreationPolicy.STATELESS));

        if (!props.isEnabled()) {
            http.authorizeHttpRequests(a -> a.anyRequest().permitAll());
            return http.build();
        }

        AuthenticationEntryPoint unauthorized = (req, res, ex) -> {
            res.setHeader("WWW-Authenticate", "Basic realm=\"UrbanPulse\", Bearer realm=\"UrbanPulse\"");
            writeJson(res, mapper, HttpStatus.UNAUTHORIZED, "Authentication required");
        };
        http.httpBasic(b -> b.authenticationEntryPoint(unauthorized))
                .oauth2ResourceServer(o -> o
                        .authenticationEntryPoint(unauthorized)
                        .jwt(j -> j.decoder(tokens.decoder()).jwtAuthenticationConverter(jwtConverter)))
                .exceptionHandling(e -> e
                        .authenticationEntryPoint(unauthorized)
                        .accessDeniedHandler((req, res, ex) ->
                                writeJson(res, mapper, HttpStatus.FORBIDDEN, "You do not have access to this resource")))
                .authorizeHttpRequests(a -> a
                        .requestMatchers(HttpMethod.OPTIONS, "/**").permitAll()
                        .requestMatchers("/", "/index.html", "/app.js", "/style.css", "/favicon.ico", "/error").permitAll()
                        .requestMatchers(HttpMethod.POST, "/api/auth/login").permitAll()
                        .requestMatchers(HttpMethod.GET, "/api/auth/config").permitAll()
                        // Public portal: the ticket id is the citizen's proof of filing.
                        .requestMatchers("/api/public/**").permitAll()
                        .requestMatchers(HttpMethod.POST, "/api/classify").permitAll()
                        // Handshake only: the STOMP CONNECT frame is authenticated by StompAuthChannelInterceptor.
                        .requestMatchers("/ws", "/ws/**").permitAll()
                        .requestMatchers(HttpMethod.PATCH, "/api/complaints/*/status").hasRole("OFFICIAL")
                        .requestMatchers(HttpMethod.POST, "/api/complaints/*/images").hasRole("OFFICIAL")
                        .requestMatchers(HttpMethod.POST, "/api/complaints/escalate-overdue").hasRole("OFFICIAL")
                        .requestMatchers(HttpMethod.GET, "/api/complaints/stats", "/api/complaints/overdue",
                                "/api/complaints/escalated", "/api/complaints/clusters").hasAnyRole("OFFICIAL", "AUDITOR")
                        .anyRequest().authenticated());
        return http.build();
    }

    private static void writeJson(HttpServletResponse res, ObjectMapper mapper, HttpStatus status, String message)
            throws IOException {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("status", status.value());
        body.put("error", status.getReasonPhrase());
        body.put("message", message);
        body.put("timestamp", Instant.now().toString());
        body.put("correlationId", CorrelationId.current());
        res.setStatus(status.value());
        res.setContentType(MediaType.APPLICATION_JSON_VALUE);
        mapper.writeValue(res.getOutputStream(), body);
    }
}

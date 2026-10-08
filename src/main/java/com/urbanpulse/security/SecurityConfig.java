package com.urbanpulse.security;

import com.fasterxml.jackson.databind.ObjectMapper;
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
import org.springframework.security.web.SecurityFilterChain;

import java.io.IOException;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Role-based access: CITIZEN, OFFICIAL, AUDITOR, with HTTP Basic login.
 *
 * Off by default ({@code urbanpulse.security.enabled=false}): every request is
 * allowed. When on:
 * <ul>
 *   <li>any logged-in user can file complaints, preview classification, and read
 *       complaints, history and guidance;</li>
 *   <li>only OFFICIAL can change a status or trigger escalation;</li>
 *   <li>only OFFICIAL and AUDITOR can read stats, overdue, escalated and clusters;</li>
 *   <li>an OFFICIAL only sees and acts on their own department's complaints
 *       (enforced in the service layer via {@link AccessScope}).</li>
 * </ul>
 *
 * WORK IN PROGRESS, known gaps: users come from configuration and live in memory;
 * browsers cannot send Basic credentials on a WebSocket, and the live feed is
 * not department-scoped, so treat /ws as readable by any logged-in user; CSRF
 * protection is off because the API is stateless Basic-auth (do not add cookie
 * sessions without turning it back on); there is no rate limiting.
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
    SecurityFilterChain securityFilterChain(HttpSecurity http, UrbanPulseSecurityProperties props,
                                            ObjectMapper mapper) throws Exception {
        http.csrf(AbstractHttpConfigurer::disable)
                .cors(Customizer.withDefaults())
                .sessionManagement(s -> s.sessionCreationPolicy(SessionCreationPolicy.STATELESS));

        if (!props.isEnabled()) {
            http.authorizeHttpRequests(a -> a.anyRequest().permitAll());
            return http.build();
        }

        http.httpBasic(b -> b.authenticationEntryPoint((req, res, ex) -> {
                    res.setHeader("WWW-Authenticate", "Basic realm=\"UrbanPulse\"");
                    writeJson(res, mapper, HttpStatus.UNAUTHORIZED, "Authentication required");
                }))
                .exceptionHandling(e -> e.accessDeniedHandler((req, res, ex) ->
                        writeJson(res, mapper, HttpStatus.FORBIDDEN, "You do not have access to this resource")))
                .authorizeHttpRequests(a -> a
                        .requestMatchers(HttpMethod.OPTIONS, "/**").permitAll()
                        .requestMatchers("/", "/index.html", "/app.js", "/style.css", "/favicon.ico", "/error").permitAll()
                        .requestMatchers(HttpMethod.PATCH, "/api/complaints/*/status").hasRole("OFFICIAL")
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
        res.setStatus(status.value());
        res.setContentType(MediaType.APPLICATION_JSON_VALUE);
        mapper.writeValue(res.getOutputStream(), body);
    }
}

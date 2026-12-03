package com.urbanpulse.api;

import com.urbanpulse.security.JwtTokenService;
import com.urbanpulse.security.UrbanPulseSecurityProperties;
import com.urbanpulse.security.UrbanPulseUser;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.authentication.AuthenticationManager;
import org.springframework.security.authentication.AuthenticationServiceException;
import org.springframework.security.authentication.ProviderManager;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.authentication.dao.DaoAuthenticationProvider;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.AuthenticationException;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.core.userdetails.UserDetailsService;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Token login for the frontends.
 * <ul>
 *   <li>{@code GET /api/auth/config}: public; tells a frontend whether to show a login screen.</li>
 *   <li>{@code POST /api/auth/login}: username + password -> bearer token (JWT).</li>
 *   <li>{@code GET /api/auth/me}: who the current token or Basic credentials belong to.</li>
 * </ul>
 */
@RestController
@RequestMapping("/api/auth")
public class AuthController {

    public record LoginRequest(@NotBlank(message = "username is required") String username,
                               @NotBlank(message = "password is required") String password) {
    }

    public record LoginResponse(String token, String tokenType, Instant expiresAt,
                                String username, String role, String department) {
    }

    public record CurrentUser(String username, String role, String department) {
    }

    private final UrbanPulseSecurityProperties props;
    private final JwtTokenService tokens;
    private final AuthenticationManager authenticationManager;

    public AuthController(UrbanPulseSecurityProperties props, JwtTokenService tokens,
                          UserDetailsService users, PasswordEncoder encoder) {
        this.props = props;
        this.tokens = tokens;
        DaoAuthenticationProvider provider = new DaoAuthenticationProvider(encoder);
        provider.setUserDetailsService(users);
        this.authenticationManager = new ProviderManager(provider);
    }

    @GetMapping("/config")
    public Map<String, Object> config() {
        return Map.of("securityEnabled", props.isEnabled());
    }

    @PostMapping("/login")
    public ResponseEntity<?> login(@Valid @RequestBody LoginRequest request) {
        if (!props.isEnabled()) {
            return error(HttpStatus.NOT_FOUND, "Login is not enabled on this server (urbanpulse.security.enabled=false)");
        }
        Authentication auth;
        try {
            auth = authenticationManager.authenticate(
                    UsernamePasswordAuthenticationToken.unauthenticated(request.username(), request.password()));
        } catch (AuthenticationServiceException e) {
            throw e;
        } catch (AuthenticationException e) {
            return error(HttpStatus.UNAUTHORIZED, "Wrong username or password");
        }
        UrbanPulseUser user = (UrbanPulseUser) auth.getPrincipal();
        JwtTokenService.IssuedToken issued = tokens.issue(user);
        return ResponseEntity.ok(new LoginResponse(issued.token(), "Bearer", issued.expiresAt(),
                user.getUsername(), role(user), user.getDepartment()));
    }

    @GetMapping("/me")
    public ResponseEntity<?> me() {
        Authentication auth = SecurityContextHolder.getContext().getAuthentication();
        if (!props.isEnabled() || auth == null || !(auth.getPrincipal() instanceof UrbanPulseUser user)) {
            return error(HttpStatus.UNAUTHORIZED, "Not logged in");
        }
        return ResponseEntity.ok(new CurrentUser(user.getUsername(), role(user), user.getDepartment()));
    }

    private static String role(UrbanPulseUser user) {
        return user.getAuthorities().stream().map(GrantedAuthority::getAuthority)
                .filter(a -> a.startsWith("ROLE_")).map(a -> a.substring(5)).findFirst().orElse(null);
    }

    private static ResponseEntity<Map<String, Object>> error(HttpStatus status, String message) {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("status", status.value());
        body.put("error", status.getReasonPhrase());
        body.put("message", message);
        body.put("timestamp", Instant.now().toString());
        return ResponseEntity.status(status).body(body);
    }
}

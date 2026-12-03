package com.urbanpulse.security;

import com.nimbusds.jose.jwk.source.ImmutableSecret;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.oauth2.jose.jws.MacAlgorithm;
import org.springframework.security.oauth2.jwt.JwsHeader;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.JwtClaimsSet;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.security.oauth2.jwt.JwtEncoder;
import org.springframework.security.oauth2.jwt.JwtEncoderParameters;
import org.springframework.security.oauth2.jwt.NimbusJwtDecoder;
import org.springframework.security.oauth2.jwt.NimbusJwtEncoder;
import org.springframework.stereotype.Component;

import javax.crypto.SecretKey;
import javax.crypto.spec.SecretKeySpec;
import java.nio.charset.StandardCharsets;
import java.security.SecureRandom;
import java.time.Duration;
import java.time.Instant;

/**
 * Issues and verifies the HS256 bearer tokens used by the frontends and the
 * WebSocket CONNECT frame. A token names the user, their role and (for an
 * OFFICIAL) their department; the role and department are re-read from the
 * user store on every request, so a changed account takes effect at once.
 */
@Component
public class JwtTokenService {

    public static final String ISSUER = "urbanpulse";
    private static final Logger log = LoggerFactory.getLogger(JwtTokenService.class);

    private final JwtEncoder encoder;
    private final JwtDecoder decoder;
    private final Duration ttl;

    public JwtTokenService(UrbanPulseSecurityProperties props) {
        SecretKey key = new SecretKeySpec(secretBytes(props), "HmacSHA256");
        this.encoder = new NimbusJwtEncoder(new ImmutableSecret<>(key));
        this.decoder = NimbusJwtDecoder.withSecretKey(key).macAlgorithm(MacAlgorithm.HS256).build();
        this.ttl = Duration.ofMinutes(props.getJwt().getTtlMinutes());
    }

    private static byte[] secretBytes(UrbanPulseSecurityProperties props) {
        String secret = props.getJwt().getSecret();
        if (secret == null || secret.isBlank()) {
            if (props.isEnabled()) {
                log.warn("urbanpulse.security.jwt.secret is not set: using a random secret, so tokens stop working after a restart");
            }
            byte[] random = new byte[32];
            new SecureRandom().nextBytes(random);
            return random;
        }
        byte[] bytes = secret.getBytes(StandardCharsets.UTF_8);
        if (bytes.length < 32) {
            throw new IllegalStateException("urbanpulse.security.jwt.secret must be at least 32 bytes");
        }
        return bytes;
    }

    /** A signed token for this user. */
    public IssuedToken issue(UrbanPulseUser user) {
        Instant now = Instant.now();
        Instant expires = now.plus(ttl);
        String role = user.getAuthorities().stream().map(GrantedAuthority::getAuthority)
                .filter(a -> a.startsWith("ROLE_")).map(a -> a.substring(5)).findFirst().orElse(null);
        JwtClaimsSet.Builder claims = JwtClaimsSet.builder()
                .issuer(ISSUER)
                .subject(user.getUsername())
                .issuedAt(now)
                .expiresAt(expires)
                .claim("role", role);
        if (user.getDepartment() != null) {
            claims.claim("department", user.getDepartment());
        }
        JwsHeader header = JwsHeader.with(MacAlgorithm.HS256).build();
        String token = encoder.encode(JwtEncoderParameters.from(header, claims.build())).getTokenValue();
        return new IssuedToken(token, expires);
    }

    /** Verifies signature, expiry and issuer; throws a JwtException when the token is not acceptable. */
    public Jwt decode(String token) {
        Jwt jwt = decoder.decode(token);
        if (!ISSUER.equals(jwt.getClaimAsString("iss"))) {
            throw new org.springframework.security.oauth2.jwt.BadJwtException("Unexpected token issuer");
        }
        return jwt;
    }

    public JwtDecoder decoder() {
        return this::decode;
    }

    public record IssuedToken(String token, Instant expiresAt) {
    }
}

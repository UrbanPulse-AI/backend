package com.urbanpulse.security;

import org.springframework.boot.context.properties.ConfigurationProperties;

import java.util.ArrayList;
import java.util.List;

/**
 * Settings under {@code urbanpulse.security}.
 *
 * Authentication is opt-in. With {@code enabled=false} (the default) every
 * request is allowed, which is what the demo UI and most tests rely on. When on,
 * callers log in with HTTP Basic or with a JWT from {@code POST /api/auth/login}.
 * Users are listed in configuration; there is no self-registration or password reset.
 */
@ConfigurationProperties(prefix = "urbanpulse.security")
public class UrbanPulseSecurityProperties {

    public enum Role { CITIZEN, OFFICIAL, AUDITOR }

    /** One configured account. */
    public static class User {
        private String username;
        private String password;
        private Role role;
        /** Required for OFFICIAL: the only department they may see and act on. */
        private String department;

        public String getUsername() {
            return username;
        }

        public void setUsername(String username) {
            this.username = username;
        }

        public String getPassword() {
            return password;
        }

        public void setPassword(String password) {
            this.password = password;
        }

        public Role getRole() {
            return role;
        }

        public void setRole(Role role) {
            this.role = role;
        }

        public String getDepartment() {
            return department;
        }

        public void setDepartment(String department) {
            this.department = department;
        }
    }

    /** Signing settings for the bearer tokens issued by {@code POST /api/auth/login}. */
    public static class Jwt {
        /** HMAC-SHA256 secret, at least 32 bytes. Empty: a random secret per start. */
        private String secret = "";
        private long ttlMinutes = 60;

        public String getSecret() {
            return secret;
        }

        public void setSecret(String secret) {
            this.secret = secret;
        }

        public long getTtlMinutes() {
            return ttlMinutes;
        }

        public void setTtlMinutes(long ttlMinutes) {
            this.ttlMinutes = ttlMinutes;
        }
    }

    private boolean enabled = false;
    private List<User> users = new ArrayList<>();
    private Jwt jwt = new Jwt();

    public Jwt getJwt() {
        return jwt;
    }

    public void setJwt(Jwt jwt) {
        this.jwt = jwt;
    }

    public boolean isEnabled() {
        return enabled;
    }

    public void setEnabled(boolean enabled) {
        this.enabled = enabled;
    }

    public List<User> getUsers() {
        return users;
    }

    public void setUsers(List<User> users) {
        this.users = users;
    }
}

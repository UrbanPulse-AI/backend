package com.urbanpulse.security;

import org.springframework.boot.context.properties.ConfigurationProperties;

import java.util.ArrayList;
import java.util.List;

/**
 * Settings under {@code urbanpulse.security}.
 *
 * WORK IN PROGRESS: authentication is opt-in. With {@code enabled=false}
 * (the default) every request is allowed, which is what the demo UI and most
 * tests rely on. Users are listed in configuration and held in memory; there is
 * no registration, password reset or token login yet.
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

    private boolean enabled = false;
    private List<User> users = new ArrayList<>();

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

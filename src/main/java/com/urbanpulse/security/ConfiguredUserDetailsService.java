package com.urbanpulse.security;

import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.userdetails.UserDetails;
import org.springframework.security.core.userdetails.UserDetailsService;
import org.springframework.security.core.userdetails.UsernameNotFoundException;
import org.springframework.security.crypto.password.PasswordEncoder;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Looks users up from the configured list and returns {@link UrbanPulseUser}s.
 *
 * Why not Spring's InMemoryUserDetailsManager: it returns a plain {@code User}
 * copy, which silently drops the department an OFFICIAL is limited to. Each
 * lookup here returns a fresh object because Spring erases credentials on the
 * object after login; sharing one instance would break the second login.
 */
public class ConfiguredUserDetailsService implements UserDetailsService {

    private record Account(String username, String encodedPassword, String role, String department) {
    }

    private final Map<String, Account> accounts = new HashMap<>();

    public ConfiguredUserDetailsService(List<UrbanPulseSecurityProperties.User> users, PasswordEncoder encoder) {
        for (UrbanPulseSecurityProperties.User u : users) {
            if (u.getUsername() == null || u.getPassword() == null || u.getRole() == null) {
                throw new IllegalStateException("Each urbanpulse.security user needs username, password and role");
            }
            if (u.getRole() == UrbanPulseSecurityProperties.Role.OFFICIAL
                    && (u.getDepartment() == null || u.getDepartment().isBlank())) {
                throw new IllegalStateException("OFFICIAL user '" + u.getUsername() + "' needs a department");
            }
            Account previous = accounts.put(u.getUsername(),
                    new Account(u.getUsername(), encoder.encode(u.getPassword()), u.getRole().name(), u.getDepartment()));
            if (previous != null) {
                throw new IllegalStateException("Duplicate urbanpulse.security username: " + u.getUsername());
            }
        }
    }

    @Override
    public UserDetails loadUserByUsername(String username) throws UsernameNotFoundException {
        Account a = accounts.get(username);
        if (a == null) {
            throw new UsernameNotFoundException("Unknown user");
        }
        return new UrbanPulseUser(a.username(), a.encodedPassword(),
                List.of(new SimpleGrantedAuthority("ROLE_" + a.role())), a.department());
    }
}

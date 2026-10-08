package com.urbanpulse.security;

import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.core.userdetails.User;

import java.util.Collection;

/** A logged-in user that also carries the department an OFFICIAL is limited to. */
public class UrbanPulseUser extends User {

    private final String department;

    public UrbanPulseUser(String username, String password,
                          Collection<? extends GrantedAuthority> authorities, String department) {
        super(username, password, authorities);
        this.department = department;
    }

    public String getDepartment() {
        return department;
    }
}

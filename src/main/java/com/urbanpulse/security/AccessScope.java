package com.urbanpulse.security;

import com.urbanpulse.model.Complaint;
import org.springframework.security.authentication.AnonymousAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Component;

import java.util.Optional;

/**
 * Answers "who is calling, and what may they see?" for the service layer.
 *
 * An authenticated OFFICIAL is restricted to complaints routed to their own
 * department. Everyone else (citizens, auditors, and all callers when security
 * is disabled) is not restricted here.
 *
 * Fails closed: an OFFICIAL whose department cannot be determined is allowed
 * to see nothing, rather than everything.
 *
 * Citizens may read every complaint (the city map is public by design), but
 * {@link Complaint#getFiledBy()} is never serialised, and only the filer sees a
 * complaint in {@code GET /api/complaints/mine}.
 */
@Component
public class AccessScope {

    /** The current user's name, or null when nobody is authenticated. */
    public String username() {
        Authentication auth = current();
        return auth == null ? null : auth.getName();
    }

    /** True when the caller is logged in with this role (CITIZEN, OFFICIAL or AUDITOR). */
    public boolean hasRole(String role) {
        Authentication auth = current();
        return auth != null && auth.getAuthorities().stream().anyMatch(a -> a.getAuthority().equals("ROLE_" + role));
    }

    /** True when the caller is an authenticated OFFICIAL, who may see only one department. */
    public boolean isRestricted() {
        Authentication auth = current();
        return auth != null && auth.getAuthorities().stream().anyMatch(a -> a.getAuthority().equals("ROLE_OFFICIAL"));
    }

    /** The department a restricted caller is limited to; empty if unrestricted or unknown. */
    public Optional<String> department() {
        if (!isRestricted()) {
            return Optional.empty();
        }
        Object principal = current().getPrincipal();
        if (principal instanceof UrbanPulseUser user && user.getDepartment() != null && !user.getDepartment().isBlank()) {
            return Optional.of(user.getDepartment());
        }
        return Optional.empty();
    }

    /**
     * What the caller may see, as a cache key: {@code all}, {@code dept:<name>} or
     * {@code none}. Anything cached from scope-filtered data must include this in
     * its key, or one department's official could be served another's numbers.
     * Citizens, auditors and callers with login off all see everything, so they
     * share {@code all}.
     */
    public String cacheKey() {
        if (!isRestricted()) {
            return "all";
        }
        return department().map(d -> "dept:" + d).orElse("none");
    }

    /** True when the caller may see this complaint. */
    public boolean allows(Complaint complaint) {
        if (!isRestricted()) {
            return true;
        }
        return department().map(d -> d.equals(complaint.getDepartment())).orElse(false);
    }

    private Authentication current() {
        Authentication auth = SecurityContextHolder.getContext().getAuthentication();
        if (auth == null || !auth.isAuthenticated() || auth instanceof AnonymousAuthenticationToken) {
            return null;
        }
        return auth;
    }
}

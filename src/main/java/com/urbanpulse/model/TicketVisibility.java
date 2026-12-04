package com.urbanpulse.model;

import org.springframework.security.authentication.AnonymousAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;

import java.util.function.Supplier;

/**
 * Decides whether a complaint's ticket id goes into its JSON.
 *
 * The ticket id works like a receipt: anyone holding it can track the complaint,
 * add photos and give feedback (which can reopen it). So it is shown to the
 * citizen who filed it, to officials and auditors, and to everyone when login is
 * off (then the whole API is open anyway); never to other citizens browsing the map.
 *
 * Code that serialises on behalf of a wider audience than the current caller (the
 * city-wide live feed) wraps the call in {@link #hidden(Supplier)}; the officials-only
 * department feed uses {@link #shown(Supplier)}.
 */
public final class TicketVisibility {

    private static final ThreadLocal<Boolean> OVERRIDE = new ThreadLocal<>();

    private TicketVisibility() {
    }

    public static <T> T hidden(Supplier<T> work) {
        return with(false, work);
    }

    public static <T> T shown(Supplier<T> work) {
        return with(true, work);
    }

    private static <T> T with(boolean visible, Supplier<T> work) {
        Boolean previous = OVERRIDE.get();
        OVERRIDE.set(visible);
        try {
            return work.get();
        } finally {
            if (previous == null) {
                OVERRIDE.remove();
            } else {
                OVERRIDE.set(previous);
            }
        }
    }

    static boolean allows(Complaint complaint) {
        Boolean forced = OVERRIDE.get();
        if (forced != null) {
            return forced;
        }
        Authentication auth = SecurityContextHolder.getContext().getAuthentication();
        if (auth == null || !auth.isAuthenticated() || auth instanceof AnonymousAuthenticationToken) {
            // Only reachable on open endpoints: with login on, every endpoint that returns
            // a Complaint requires a login, so this is the login-off case.
            return true;
        }
        boolean staff = auth.getAuthorities().stream().anyMatch(a ->
                a.getAuthority().equals("ROLE_OFFICIAL") || a.getAuthority().equals("ROLE_AUDITOR"));
        return staff || auth.getName().equals(complaint.getFiledBy());
    }
}

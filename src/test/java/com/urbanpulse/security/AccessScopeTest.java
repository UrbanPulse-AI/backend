package com.urbanpulse.security;

import com.urbanpulse.model.Complaint;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.security.authentication.AnonymousAuthenticationToken;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.AuthorityUtils;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.core.userdetails.User;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/** Plain unit tests for who may see what, including the fail-closed cases. */
class AccessScopeTest {

    private final AccessScope scope = new AccessScope();

    @AfterEach
    void clearContext() {
        SecurityContextHolder.clearContext();
    }

    private static Complaint inDepartment(String department) {
        Complaint c = new Complaint();
        c.setDepartment(department);
        return c;
    }

    private static void login(Object principal, String role) {
        SecurityContextHolder.getContext().setAuthentication(new UsernamePasswordAuthenticationToken(
                principal, null, List.of(new SimpleGrantedAuthority("ROLE_" + role))));
    }

    @Test
    void nobodyLoggedInIsNotRestricted() {
        assertThat(scope.isRestricted()).isFalse();
        assertThat(scope.allows(inDepartment("Sanitation Department"))).isTrue();
        assertThat(scope.username()).isNull();
    }

    @Test
    void anonymousIsNotRestrictedAndHasNoName() {
        SecurityContextHolder.getContext().setAuthentication(new AnonymousAuthenticationToken(
                "key", "anonymousUser", AuthorityUtils.createAuthorityList("ROLE_ANONYMOUS")));

        assertThat(scope.isRestricted()).isFalse();
        assertThat(scope.username()).isNull();
    }

    @Test
    void officialSeesOnlyTheirOwnDepartment() {
        login(new UrbanPulseUser("o", "x", List.of(new SimpleGrantedAuthority("ROLE_OFFICIAL")), "Water Supply Board"), "OFFICIAL");

        assertThat(scope.isRestricted()).isTrue();
        assertThat(scope.department()).contains("Water Supply Board");
        assertThat(scope.allows(inDepartment("Water Supply Board"))).isTrue();
        assertThat(scope.allows(inDepartment("Sanitation Department"))).isFalse();
        assertThat(scope.allows(inDepartment(null))).isFalse();
    }

    @Test
    void officialWithNoKnownDepartmentSeesNothing() {
        // A plain Spring User carries no department: must deny, not allow everything.
        login(new User("o", "x", List.of(new SimpleGrantedAuthority("ROLE_OFFICIAL"))), "OFFICIAL");

        assertThat(scope.isRestricted()).isTrue();
        assertThat(scope.department()).isEmpty();
        assertThat(scope.allows(inDepartment("Water Supply Board"))).isFalse();
    }

    @Test
    void officialWithBlankDepartmentSeesNothing() {
        login(new UrbanPulseUser("o", "x", List.of(new SimpleGrantedAuthority("ROLE_OFFICIAL")), " "), "OFFICIAL");

        assertThat(scope.allows(inDepartment("Water Supply Board"))).isFalse();
    }

    @Test
    void auditorAndCitizenAreNotRestricted() {
        login(new UrbanPulseUser("a", "x", List.of(new SimpleGrantedAuthority("ROLE_AUDITOR")), null), "AUDITOR");
        assertThat(scope.isRestricted()).isFalse();
        assertThat(scope.allows(inDepartment("Anything"))).isTrue();

        login(new UrbanPulseUser("c", "x", List.of(new SimpleGrantedAuthority("ROLE_CITIZEN")), null), "CITIZEN");
        assertThat(scope.isRestricted()).isFalse();
        assertThat(scope.username()).isEqualTo("c");
    }
}

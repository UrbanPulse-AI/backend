package com.urbanpulse.security;

import org.springframework.core.convert.converter.Converter;
import org.springframework.security.authentication.AbstractAuthenticationToken;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.userdetails.UserDetails;
import org.springframework.security.core.userdetails.UserDetailsService;
import org.springframework.security.core.userdetails.UsernameNotFoundException;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.server.resource.InvalidBearerTokenException;

/**
 * Turns a verified JWT into the same kind of authentication HTTP Basic produces
 * (an {@link UrbanPulseUser} principal), so {@link AccessScope} treats both alike.
 * The account is looked up again so a removed user or changed department is not
 * carried around inside old tokens.
 */
public class JwtUserAuthenticationConverter implements Converter<Jwt, AbstractAuthenticationToken> {

    private final UserDetailsService users;

    public JwtUserAuthenticationConverter(UserDetailsService users) {
        this.users = users;
    }

    @Override
    public AbstractAuthenticationToken convert(Jwt jwt) {
        return toAuthentication(jwt.getSubject());
    }

    UsernamePasswordAuthenticationToken toAuthentication(String username) {
        UserDetails user;
        try {
            user = users.loadUserByUsername(username);
        } catch (UsernameNotFoundException e) {
            throw new InvalidBearerTokenException("Token user no longer exists");
        }
        return UsernamePasswordAuthenticationToken.authenticated(user, null, user.getAuthorities());
    }
}

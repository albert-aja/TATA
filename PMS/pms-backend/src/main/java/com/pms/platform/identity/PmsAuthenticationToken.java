package com.pms.platform.identity;

import java.util.Collection;
import org.springframework.security.authentication.AbstractAuthenticationToken;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.oauth2.jwt.Jwt;

public class PmsAuthenticationToken extends AbstractAuthenticationToken {

    private final PmsPrincipal principal;
    private final Jwt jwt;

    public PmsAuthenticationToken(PmsPrincipal principal, Jwt jwt, Collection<? extends GrantedAuthority> authorities) {
        super(authorities);
        this.principal = principal;
        this.jwt = jwt;
        setAuthenticated(true);
    }

    @Override public Object getCredentials() { return jwt; }
    @Override public Object getPrincipal() { return principal; }
}

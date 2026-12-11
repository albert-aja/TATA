package com.pms.platform.identity;

import com.pms.iam.ScopeGrantQuery;
import com.pms.iam.StaffProfile;
import com.pms.iam.StaffProfileRepository;
import com.pms.iam.StaffStatus;
import com.pms.platform.scope.ScopeContext;
import com.pms.platform.scope.ScopeGrantView;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;
import org.springframework.core.convert.converter.Converter;
import org.springframework.security.authentication.AbstractAuthenticationToken;
import org.springframework.security.authentication.BadCredentialsException;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.stereotype.Component;

/**
 * Turns a validated token into a PMS principal. The token proves identity only; access exists
 * solely through an ACTIVE local staff profile and its current grants (ADR-002).
 */
@Component
public class IdentityJwtConverter implements Converter<Jwt, AbstractAuthenticationToken> {

    private final IdentityProperties properties;
    private final StaffProfileRepository profiles;
    private final ScopeGrantQuery grantQuery;

    public IdentityJwtConverter(IdentityProperties properties, StaffProfileRepository profiles, ScopeGrantQuery grantQuery) {
        this.properties = properties;
        this.profiles = profiles;
        this.grantQuery = grantQuery;
    }

    @Override
    public AbstractAuthenticationToken convert(Jwt jwt) {
        AuthenticatedIdentity identity = identityOf(jwt);
        if (!properties.trusts(identity.issuer())) {
            throw new BadCredentialsException("Untrusted issuer");
        }
        if (identity.principalType() == null || !properties.allowedPrincipalTypes().contains(identity.principalType())) {
            throw new BadCredentialsException("Principal type not allowed");
        }
        StaffProfile profile = profiles.findByIdentityIssuerAndAuthSubject(identity.issuer(), identity.subject())
                .filter(p -> p.getStatus() == StaffStatus.ACTIVE)
                .orElseThrow(() -> new BadCredentialsException("No active staff profile"));

        List<ScopeGrantView> grants = grantQuery.activeGrantsFor(profile.getId());
        Set<String> permissions = grants.stream().map(ScopeGrantView::permissionCode).collect(Collectors.toSet());
        PmsPrincipal principal = new PmsPrincipal(profile.getId(), identity.issuer(), identity.subject(),
                permissions, ScopeContext.empty());
        return new PmsAuthenticationToken(principal, jwt,
                permissions.stream().map(SimpleGrantedAuthority::new).collect(Collectors.toList()));
    }

    private AuthenticatedIdentity identityOf(Jwt jwt) {
        String issuer = jwt.getClaimAsString("iss");
        Object meta = jwt.getClaim("app_metadata");
        String type = meta instanceof Map<?, ?> m && m.get("principal_type") instanceof String s ? s : null;
        return new AuthenticatedIdentity(issuer, jwt.getSubject(), type, jwt.getClaimAsString("email"));
    }
}

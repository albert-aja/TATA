package com.pms.platform.identity;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import com.pms.platform.scope.ScopeContext;
import com.pms.platform.scope.ScopeService;
import com.pms.iam.StaffProfile;
import com.pms.iam.StaffProfileRepository;
import com.pms.iam.StaffStatus;
import com.pms.platform.scope.ScopeGrantView;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.security.authentication.BadCredentialsException;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.oauth2.jwt.Jwt;

class IdentityJwtConverterTest {

    static final String ISS = "https://idp.example/auth/v1";
    StaffProfileRepository profiles = mock(StaffProfileRepository.class);
    ScopeService scopeService = mock(ScopeService.class);
    IdentityJwtConverter converter;

    @BeforeEach
    void setUp() {
        var props = new IdentityProperties(
                List.of(new IdentityProperties.Issuer(ISS, "https://idp.example/jwks", "authenticated")),
                List.of("staff"));
        converter = new IdentityJwtConverter(props, profiles, scopeService);
    }

    private Jwt jwt(String iss, String sub, Map<String, Object> appMetadata) {
        Jwt.Builder b = Jwt.withTokenValue("t").header("alg", "RS256").subject(sub)
                .issuedAt(Instant.now()).expiresAt(Instant.now().plusSeconds(60));
        if (iss != null) b.issuer(iss);
        if (appMetadata != null) b.claim("app_metadata", appMetadata);
        return b.build();
    }

    private StaffProfile profile(StaffStatus status) {
        StaffProfile p = new StaffProfile();
        p.setStatus(status);
        return p;
    }

    @Test
    void acceptsActiveStaffAndMapsPermissionsToAuthorities() {
        StaffProfile p = profile(StaffStatus.ACTIVE);
        when(profiles.findByIdentityIssuerAndAuthSubject(ISS, "u1")).thenReturn(Optional.of(p));
        var catalog = new com.pms.platform.scope.ScopeCatalog() {
            public java.util.Set<UUID> allFactories() { return java.util.Set.of(); }
            public java.util.Set<UUID> factoriesOfLegalEntity(UUID id) { return java.util.Set.of(); }
            public Optional<UUID> factoryOfWarehouse(UUID id) { return Optional.empty(); }
        };
        when(scopeService.contextFor(any())).thenReturn(ScopeContext.of(List.of(
                new ScopeGrantView("ORG_VIEW", "ORG", null), new ScopeGrantView("ORG_VIEW", "FACTORY", UUID.randomUUID())), catalog));
        var auth = converter.convert(jwt(ISS, "u1", Map.of("principal_type", "staff")));
        assertThat(auth.getAuthorities().stream().map(GrantedAuthority::getAuthority)).containsExactly("ORG_VIEW");
        assertThat(auth.getPrincipal()).isInstanceOf(PmsPrincipal.class);
    }

    @Test
    void rejectsCustomerPrincipalType() {
        assertThatThrownBy(() -> converter.convert(jwt(ISS, "u1", Map.of("principal_type", "customer"))))
                .isInstanceOf(BadCredentialsException.class);
    }

    @Test
    void rejectsMissingPrincipalTypeClaimAndMissingAppMetadata() {
        assertThatThrownBy(() -> converter.convert(jwt(ISS, "u1", Map.of()))).isInstanceOf(BadCredentialsException.class);
        assertThatThrownBy(() -> converter.convert(jwt(ISS, "u1", null))).isInstanceOf(BadCredentialsException.class);
    }

    @Test
    void rejectsUnknownIssuer() {
        assertThatThrownBy(() -> converter.convert(jwt("https://evil.example", "u1", Map.of("principal_type", "staff"))))
                .isInstanceOf(BadCredentialsException.class);
    }

    @Test
    void rejectsInactiveProfile() {
        when(profiles.findByIdentityIssuerAndAuthSubject(anyString(), anyString()))
                .thenReturn(Optional.of(profile(StaffStatus.INACTIVE)));
        assertThatThrownBy(() -> converter.convert(jwt(ISS, "u1", Map.of("principal_type", "staff"))))
                .isInstanceOf(BadCredentialsException.class);
    }

    @Test
    void rejectsWhenNoLocalProfileEvenIfSubjectExistsUnderAnotherIssuer() {
        when(profiles.findByIdentityIssuerAndAuthSubject(ISS, "u1")).thenReturn(Optional.empty());
        assertThatThrownBy(() -> converter.convert(jwt(ISS, "u1", Map.of("principal_type", "staff"))))
                .isInstanceOf(BadCredentialsException.class);
    }
}

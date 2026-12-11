package com.pms.platform.identity;

import java.util.List;
import org.springframework.boot.context.properties.ConfigurationProperties;

/** Trusted issuers and accepted principal types (ADR-012: adding an issuer is configuration only). */
@ConfigurationProperties("pms.identity")
public record IdentityProperties(List<Issuer> issuers, List<String> allowedPrincipalTypes) {

    public IdentityProperties {
        issuers = issuers == null ? List.of() : List.copyOf(issuers);
        allowedPrincipalTypes = allowedPrincipalTypes == null || allowedPrincipalTypes.isEmpty()
                ? List.of("staff") : List.copyOf(allowedPrincipalTypes);
    }

    public record Issuer(String issuer, String jwksUri, String audience) { }

    public boolean trusts(String issuer) {
        return issuers.stream().anyMatch(i -> i.issuer().equals(issuer));
    }
}

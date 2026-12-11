package com.pms.platform.identity;

import org.springframework.security.oauth2.jwt.JwtDecoder;

/** Creates the token decoder for one trusted issuer; replaced in tests. */
public interface IssuerDecoderFactory {
    JwtDecoder create(IdentityProperties.Issuer issuer);
}

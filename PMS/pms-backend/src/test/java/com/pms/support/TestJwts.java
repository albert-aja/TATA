package com.pms.support;

import com.nimbusds.jose.JWSAlgorithm;
import com.nimbusds.jose.JWSHeader;
import com.nimbusds.jose.crypto.RSASSASigner;
import com.nimbusds.jwt.JWTClaimsSet;
import com.nimbusds.jwt.SignedJWT;
import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.security.interfaces.RSAPrivateKey;
import java.security.interfaces.RSAPublicKey;
import java.time.Instant;
import java.util.Date;
import java.util.Map;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.security.oauth2.jwt.NimbusJwtDecoder;

/** Signs identity-only test tokens with a throwaway RSA key. */
public final class TestJwts {

    public static final String ISSUER = "https://localhost/auth/v1";
    public static final String SECOND_ISSUER = "https://second.example/auth/v1";
    private static final RSAPrivateKey PRIVATE;
    private static final RSAPublicKey PUBLIC;

    static {
        try {
            KeyPairGenerator g = KeyPairGenerator.getInstance("RSA");
            g.initialize(2048);
            KeyPair kp = g.generateKeyPair();
            PRIVATE = (RSAPrivateKey) kp.getPrivate();
            PUBLIC = (RSAPublicKey) kp.getPublic();
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }

    private TestJwts() { }

    public static JwtDecoder decoder() {
        return NimbusJwtDecoder.withPublicKey(PUBLIC).build();
    }

    /** JWKS document (public key only) as served by an identity provider. */
    public static String jwksJson() {
        return new com.nimbusds.jose.jwk.JWKSet(new com.nimbusds.jose.jwk.RSAKey.Builder(PUBLIC).keyID("test-key").build()).toString();
    }

    /** Fully controllable token for validator tests. alg is RS256 or HS256 (signed with a throwaway secret). */
    public static String custom(String issuer, String audience, Instant expiresAt, String alg) {
        try {
            JWTClaimsSet claims = new JWTClaimsSet.Builder().issuer(issuer).subject("s").audience(audience)
                    .issueTime(Date.from(expiresAt.minusSeconds(1200))).expirationTime(Date.from(expiresAt)).build();
            if (alg.equals("HS256")) {
                SignedJWT jwt = new SignedJWT(new JWSHeader(JWSAlgorithm.HS256), claims);
                jwt.sign(new com.nimbusds.jose.crypto.MACSigner(new byte[32]));
                return jwt.serialize();
            }
            SignedJWT jwt = new SignedJWT(new JWSHeader.Builder(JWSAlgorithm.RS256).keyID("test-key").build(), claims);
            jwt.sign(new RSASSASigner(PRIVATE));
            return jwt.serialize();
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }

    /** principalType null = claim absent. */
    public static String token(String issuer, String subject, String principalType) {
        try {
            JWTClaimsSet.Builder b = new JWTClaimsSet.Builder()
                    .issuer(issuer).subject(subject).audience("authenticated")
                    .issueTime(new Date()).expirationTime(Date.from(Instant.now().plusSeconds(600)));
            if (principalType != null) {
                b.claim("app_metadata", Map.of("principal_type", principalType));
            }
            SignedJWT jwt = new SignedJWT(new JWSHeader(JWSAlgorithm.RS256), b.build());
            jwt.sign(new RSASSASigner(PRIVATE));
            return jwt.serialize();
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }
}

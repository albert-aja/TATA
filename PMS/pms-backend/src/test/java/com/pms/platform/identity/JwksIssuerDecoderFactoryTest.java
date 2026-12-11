package com.pms.platform.identity;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.pms.support.TestJwts;
import com.sun.net.httpserver.HttpServer;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.security.oauth2.jwt.JwtException;

/** Exercises the real production decoder (not the test double) against a local JWKS endpoint. */
class JwksIssuerDecoderFactoryTest {

    static final String ISS = "https://idp.example/auth/v1";
    static HttpServer server;
    static JwtDecoder decoder;

    @BeforeAll
    static void start() throws Exception {
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/jwks", ex -> {
            byte[] body = TestJwts.jwksJson().getBytes(StandardCharsets.UTF_8);
            ex.getResponseHeaders().add("Content-Type", "application/json");
            ex.sendResponseHeaders(200, body.length);
            ex.getResponseBody().write(body);
            ex.close();
        });
        server.start();
        String uri = "http://127.0.0.1:" + server.getAddress().getPort() + "/jwks";
        decoder = new JwksIssuerDecoderFactory().create(new IdentityProperties.Issuer(ISS, uri, "authenticated"));
    }

    @AfterAll
    static void stop() { server.stop(0); }

    private static String rs(String iss, String aud, Instant exp) { return TestJwts.custom(iss, aud, exp, "RS256"); }

    @Test void acceptsValidTokenFromConfiguredIssuerAndAudience() {
        assertThat(decoder.decode(rs(ISS, "authenticated", Instant.now().plusSeconds(300))).getSubject()).isEqualTo("s");
    }

    @Test void rejectsWrongAudience() {
        assertThatThrownBy(() -> decoder.decode(rs(ISS, "someone-else", Instant.now().plusSeconds(300)))).isInstanceOf(JwtException.class);
    }

    @Test void rejectsIssuerThatDiffersFromTheConfiguredOne() {
        assertThatThrownBy(() -> decoder.decode(rs("https://evil.example/auth/v1", "authenticated", Instant.now().plusSeconds(300))))
                .isInstanceOf(JwtException.class);
    }

    @Test void rejectsExpiredToken() {
        assertThatThrownBy(() -> decoder.decode(rs(ISS, "authenticated", Instant.now().minusSeconds(600)))).isInstanceOf(JwtException.class);
    }

    @Test void rejectsSymmetricHs256Token() {
        assertThatThrownBy(() -> decoder.decode(TestJwts.custom(ISS, "authenticated", Instant.now().plusSeconds(300), "HS256")))
                .isInstanceOf(JwtException.class);
    }
}

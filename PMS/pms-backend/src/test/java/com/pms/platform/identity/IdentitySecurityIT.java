package com.pms.platform.identity;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.pms.support.PostgresIT;
import com.pms.support.TestDecoderConfig;
import com.pms.support.TestJwts;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.servlet.MockMvc;

@AutoConfigureMockMvc
@Import(TestDecoderConfig.class)
@TestPropertySource(properties = {
        "pms.identity.issuers[0].issuer=" + TestJwts.ISSUER,
        "pms.identity.issuers[0].jwks-uri=https://localhost/jwks",
        "pms.identity.issuers[0].audience=authenticated",
        "pms.identity.issuers[1].issuer=" + TestJwts.SECOND_ISSUER,
        "pms.identity.issuers[1].jwks-uri=https://second.example/jwks",
        "pms.identity.issuers[1].audience=authenticated"})
class IdentitySecurityIT extends PostgresIT {

    @Autowired MockMvc mvc;
    @Autowired JdbcTemplate jdbc;

    String sub;
    UUID profileId = UUID.randomUUID();

    @BeforeEach
    void profile() {
        sub = "sub-" + UUID.randomUUID();
        jdbc.update("insert into iam.staff_profile(id, identity_issuer, auth_subject, full_name) values (?, ?, ?, 'Staff')",
                profileId, TestJwts.ISSUER, sub);
        UUID role = jdbc.queryForObject("select id from iam.role where code = 'VIEWER'", UUID.class);
        jdbc.update("insert into iam.staff_scope_grant(id, staff_profile_id, role_id, scope_type) values (?, ?, ?, 'ORG')",
                UUID.randomUUID(), profileId, role);
    }

    private String bearer(String token) { return "Bearer " + token; }

    @Test
    void validStaffTokenWithLocalProfileIsAccepted() throws Exception {
        mvc.perform(get("/api/v1/_whoami").header("Authorization", bearer(TestJwts.token(TestJwts.ISSUER, sub, "staff"))))
           .andExpect(status().isOk()).andExpect(jsonPath("$.staffProfileId").value(profileId.toString()));
    }

    @Test
    void noTokenIs401() throws Exception {
        mvc.perform(get("/api/v1/_whoami")).andExpect(status().isUnauthorized());
    }

    @Test
    void validCustomerTokenIs401() throws Exception {
        mvc.perform(get("/api/v1/_whoami").header("Authorization", bearer(TestJwts.token(TestJwts.ISSUER, sub, "customer"))))
           .andExpect(status().isUnauthorized());
    }

    @Test
    void tokenWithoutPrincipalTypeIs401() throws Exception {
        mvc.perform(get("/api/v1/_whoami").header("Authorization", bearer(TestJwts.token(TestJwts.ISSUER, sub, null))))
           .andExpect(status().isUnauthorized());
    }

    @Test
    void staffTokenWithoutLocalProfileIs401() throws Exception {
        mvc.perform(get("/api/v1/_whoami").header("Authorization", bearer(TestJwts.token(TestJwts.ISSUER, "unknown-" + sub, "staff"))))
           .andExpect(status().isUnauthorized());
    }

    @Test
    void unknownIssuerIs401() throws Exception {
        mvc.perform(get("/api/v1/_whoami").header("Authorization", bearer(TestJwts.token("https://evil.example/auth/v1", sub, "staff"))))
           .andExpect(status().isUnauthorized());
    }

    @Test
    void sameSubjectUnderOtherConfiguredIssuerHasNoProfileSoIs401() throws Exception {
        mvc.perform(get("/api/v1/_whoami").header("Authorization", bearer(TestJwts.token(TestJwts.SECOND_ISSUER, sub, "staff"))))
           .andExpect(status().isUnauthorized());
    }

    @Test
    void inactiveProfileIs401() throws Exception {
        jdbc.update("update iam.staff_profile set status = 'INACTIVE' where id = ?", profileId);
        mvc.perform(get("/api/v1/_whoami").header("Authorization", bearer(TestJwts.token(TestJwts.ISSUER, sub, "staff"))))
           .andExpect(status().isUnauthorized());
    }
}

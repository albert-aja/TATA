package com.pms.item;

import static org.hamcrest.Matchers.hasItem;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.pms.support.PostgresIT;
import com.pms.support.TestDecoderConfig;
import com.pms.support.TestUsers;
import com.pms.support.TestUsers.User;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;

@AutoConfigureMockMvc
@Import(TestDecoderConfig.class)
class UomApiIT extends PostgresIT {

    @Autowired MockMvc mvc;
    @Autowired JdbcTemplate jdbc;

    User admin, factoryAdmin, viewer;
    String tag;

    @BeforeEach
    void fixture() {
        tag = UUID.randomUUID().toString().substring(0, 4).toUpperCase();
        UUID org = UUID.randomUUID(), le = UUID.randomUUID(), factory = UUID.randomUUID();
        jdbc.update("insert into org.organization(id, code, name) values (?, ?, 'O')", org, "O" + tag + org.toString().substring(0, 4));
        jdbc.update("insert into org.legal_entity(id, organization_id, code, name) values (?, ?, ?, 'LE')", le, org, "LE" + tag + le.toString().substring(0, 4));
        jdbc.update("insert into org.factory(id, organization_id, legal_entity_id, code, name) values (?, ?, ?, ?, 'F')", factory, org, le, "F" + tag + factory.toString().substring(0, 4));
        admin = TestUsers.create(jdbc, "SUPER_ADMIN", "ORG", null);
        factoryAdmin = TestUsers.create(jdbc, "SUPER_ADMIN", "FACTORY", factory);
        viewer = TestUsers.create(jdbc, "VIEWER", "ORG", null);
    }

    private String uomBody(String code, String dim) { return "{\"code\":\"" + code + "\",\"name\":\"Unit " + code + "\",\"dimension\":\"" + dim + "\"}"; }
    private String convBody(String from, String to, String factor, UUID item) {
        return "{\"fromUom\":\"" + from + "\",\"toUom\":\"" + to + "\",\"factor\":" + factor + (item == null ? "" : ",\"itemId\":\"" + item + "\"") + "}";
    }

    @Test void viewerCanReadSeededUnits() throws Exception {
        mvc.perform(get("/api/v1/uoms").header("Authorization", viewer.bearer()))
           .andExpect(status().isOk()).andExpect(jsonPath("$[*].code", hasItem("KG"))).andExpect(jsonPath("$[*].code", hasItem("PCS")));
    }

    @Test void orgWideManagerCreatesAUnitAndItIsNormalisedToUpperCase() throws Exception {
        String code = "U" + tag;
        mvc.perform(post("/api/v1/uoms").header("Authorization", admin.bearer()).contentType(MediaType.APPLICATION_JSON).content(uomBody(code.toLowerCase(), "COUNT")))
           .andExpect(status().isCreated()).andExpect(jsonPath("$.code").value(code));
        mvc.perform(post("/api/v1/uoms").header("Authorization", admin.bearer()).contentType(MediaType.APPLICATION_JSON).content(uomBody(code, "COUNT")))
           .andExpect(status().isConflict());
    }

    @Test void factoryScopedManagerAndViewerCannotCreateUnits() throws Exception {
        mvc.perform(post("/api/v1/uoms").header("Authorization", factoryAdmin.bearer()).contentType(MediaType.APPLICATION_JSON).content(uomBody("X" + tag, "COUNT")))
           .andExpect(status().isForbidden());
        mvc.perform(post("/api/v1/uoms").header("Authorization", viewer.bearer()).contentType(MediaType.APPLICATION_JSON).content(uomBody("Y" + tag, "COUNT")))
           .andExpect(status().isForbidden());
    }

    @Test void globalConversionAcrossDimensionsIsRejected() throws Exception {
        mvc.perform(post("/api/v1/uom-conversions").header("Authorization", admin.bearer()).contentType(MediaType.APPLICATION_JSON).content(convBody("KG", "L", "2", null)))
           .andExpect(status().isUnprocessableEntity());
    }

    @Test void zeroAndNegativeFactorsAreRejected() throws Exception {
        for (String f : new String[] {"0", "-1"}) {
            mvc.perform(post("/api/v1/uom-conversions").header("Authorization", admin.bearer()).contentType(MediaType.APPLICATION_JSON).content(convBody("CM", "M", f, null)))
               .andExpect(status().is4xxClientError());
        }
    }

    @Test void theReversePairOfAnExistingConversionIsRejected() throws Exception {
        mvc.perform(post("/api/v1/uom-conversions").header("Authorization", admin.bearer()).contentType(MediaType.APPLICATION_JSON).content(convBody("G", "KG", "0.002", null)))
           .andExpect(status().isConflict());
    }

    @Test void factorsWithTooManyDecimalsOrDigitsAreRejectedWith400() throws Exception {
        for (String f : new String[] {"0.0000001", "1.2345678", "1234567890123"}) {
            mvc.perform(post("/api/v1/uom-conversions").header("Authorization", admin.bearer()).contentType(MediaType.APPLICATION_JSON).content(convBody("CM", "M", f, null)))
               .andExpect(status().isBadRequest());
        }
    }

    @Test void duplicatePairIs409AndUnknownUnitIs404() throws Exception {
        mvc.perform(post("/api/v1/uom-conversions").header("Authorization", admin.bearer()).contentType(MediaType.APPLICATION_JSON).content(convBody("KG", "G", "1000", null)))
           .andExpect(status().isConflict());
        mvc.perform(post("/api/v1/uom-conversions").header("Authorization", admin.bearer()).contentType(MediaType.APPLICATION_JSON).content(convBody("KG", "NOPE", "1", null)))
           .andExpect(status().isNotFound());
    }

    @Test void itemSpecificConversionMayCrossDimensions() throws Exception {
        UUID item = UUID.randomUUID();
        jdbc.update("insert into item.item(id, code, name, kind, base_uom) values (?, ?, 'I', 'RAW_MATERIAL', 'KG')", item, "I" + tag + item.toString().substring(0, 6).toUpperCase());
        mvc.perform(post("/api/v1/uom-conversions").header("Authorization", admin.bearer()).contentType(MediaType.APPLICATION_JSON).content(convBody("BOX", "KG", "2.5", item)))
           .andExpect(status().isCreated()).andExpect(jsonPath("$.itemId").value(item.toString()));
        mvc.perform(get("/api/v1/uom-conversions").param("itemId", item.toString()).header("Authorization", viewer.bearer()))
           .andExpect(status().isOk()).andExpect(jsonPath("$[*].fromUom", hasItem("BOX")));
    }
}

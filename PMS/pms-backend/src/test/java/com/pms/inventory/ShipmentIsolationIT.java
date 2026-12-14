package com.pms.inventory;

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
class ShipmentIsolationIT extends PostgresIT {

    @Autowired MockMvc mvc;
    @Autowired JdbcTemplate jdbc;

    UUID whA, whB;
    User superAdmin, viewerA, mgrA, dispatchNoIntercompany;

    @BeforeEach
    void fixture() {
        String tag = UUID.randomUUID().toString().substring(0, 8).toUpperCase();
        UUID org = UUID.randomUUID(), le = UUID.randomUUID(), fa = UUID.randomUUID(), fb = UUID.randomUUID();
        jdbc.update("insert into org.organization(id, code, name) values (?, ?, 'O')", org, "OSI" + tag);
        jdbc.update("insert into org.legal_entity(id, organization_id, code, name) values (?, ?, ?, 'LE')", le, org, "LSI" + tag);
        jdbc.update("insert into org.factory(id, organization_id, legal_entity_id, code, name) values (?, ?, ?, ?, 'FA')", fa, org, le, "FIA" + tag);
        jdbc.update("insert into org.factory(id, organization_id, legal_entity_id, code, name) values (?, ?, ?, ?, 'FB')", fb, org, le, "FIB" + tag);
        whA = UUID.randomUUID();
        whB = UUID.randomUUID();
        jdbc.update("insert into org.warehouse(id, factory_id, code, name) values (?, ?, 'WA', 'WH A')", whA, fa);
        jdbc.update("insert into org.warehouse(id, factory_id, code, name) values (?, ?, 'WB', 'WH B')", whB, fb);

        superAdmin = TestUsers.create(jdbc, "SUPER_ADMIN", "ORG", null);
        viewerA = TestUsers.create(jdbc, "VIEWER", "WAREHOUSE", whA);
        mgrA = TestUsers.create(jdbc, "FACTORY_MANAGER", "FACTORY", fa);

        UUID roleId = UUID.randomUUID();
        jdbc.update("insert into iam.role(id, code, name, system_role) values (?, ?, 'Disp No IC', false)", roleId, "DNOIC_" + tag);
        jdbc.update("""
                insert into iam.role_permission(role_id, permission_code)
                select ?, p.code from (values ('SHIP_VIEW'), ('SHIP_MANAGE'), ('SHIP_DISPATCH')) as p(code)""", roleId);
        dispatchNoIntercompany = TestUsers.create(jdbc, "DNOIC_" + tag, "WAREHOUSE", whA);
    }

    @Test
    void enforcesOrgWidePartyManageAndWarehouseScopeIsolationAndIntercompanyPermission() throws Exception {
        String tag = UUID.randomUUID().toString().substring(0, 6).toUpperCase();

        // Factory-scoped SHIP_MANAGE cannot create global ship-to parties (org-wide required)
        mvc.perform(post("/api/v1/ship-to-parties")
                        .header("Authorization", mgrA.bearer())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"type":"CUSTOMER","code":"CUST-%s","name":"Buyer"}""".formatted(tag)))
                .andExpect(status().isForbidden());

        UUID itemId = UUID.randomUUID();
        jdbc.update("insert into item.item(id, code, name, kind, base_uom) values (?, ?, 'Widget', 'FINISHED_GOOD', 'PCS')",
                itemId, "SHP-" + tag);
        UUID partyId = UUID.randomUUID();
        jdbc.update("insert into inv.ship_to_party(id, type, code, name, legal_entity_ref) values (?, 'STORE', ?, 'Remote Store', 'LE-OTHER')",
                partyId, "STP-" + tag);

        // User without SHIP_INTERCOMPANY can create/stage/load in whA, but cannot dispatch INTERCOMPANY shipment
        String createBody = """
                {"warehouseId":"%s","shipToPartyId":"%s","lines":[{"itemId":"%s","qty":1,"uom":"PCS"}]}"""
                .formatted(whA, partyId, itemId);
        String body = mvc.perform(post("/api/v1/shipments")
                        .header("Authorization", dispatchNoIntercompany.bearer())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(createBody))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        UUID shipmentId = UUID.fromString(new com.fasterxml.jackson.databind.ObjectMapper().readTree(body).get("id").asText());

        mvc.perform(post("/api/v1/shipments/{id}/pick", shipmentId).header("Authorization", dispatchNoIntercompany.bearer()))
                .andExpect(status().isOk());
        mvc.perform(post("/api/v1/shipments/{id}/stage", shipmentId).header("Authorization", dispatchNoIntercompany.bearer()))
                .andExpect(status().isOk());
        mvc.perform(post("/api/v1/shipments/{id}/load", shipmentId).header("Authorization", dispatchNoIntercompany.bearer()))
                .andExpect(status().isOk());

        mvc.perform(post("/api/v1/shipments/{id}/dispatch", shipmentId)
                        .header("Authorization", dispatchNoIntercompany.bearer())
                        .header("Idempotency-Key", UUID.randomUUID().toString()))
                .andExpect(status().isForbidden());

        // Warehouse A user cannot query warehouse B shipments
        mvc.perform(get("/api/v1/shipments").param("warehouseId", whB.toString()).header("Authorization", viewerA.bearer()))
                .andExpect(status().isForbidden());
        mvc.perform(get("/api/v1/shipments").param("warehouseId", whA.toString()).header("Authorization", viewerA.bearer()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(1));
    }
}

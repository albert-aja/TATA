package com.pms.inventory;

import static org.hamcrest.Matchers.empty;
import static org.hamcrest.Matchers.hasItem;
import static org.hamcrest.Matchers.not;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.pms.support.PostgresIT;
import com.pms.support.TestDecoderConfig;
import com.pms.support.TestUsers;
import com.pms.support.TestUsers.User;
import java.math.BigDecimal;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Scope matrix for EVERY inventory endpoint (ADR-017: no database RLS, so this test is the safety net).
 * Add a row here whenever an inventory endpoint is added.
 */
@AutoConfigureMockMvc
@Import(TestDecoderConfig.class)
class InventoryIsolationIT extends PostgresIT {

    @Autowired MockMvc mvc;
    @Autowired JdbcTemplate jdbc;
    @Autowired InventoryPostingService posting;
    @Autowired PlatformTransactionManager txm;

    UUID fa, fb, wa1, wa2, wb1, item, adjA1, adjA2;
    User adminOrg, mgrA, viewerA, whViewerA1, mgrB, anyone;

    @BeforeEach
    void fixture() throws Exception {
        String tag = UUID.randomUUID().toString().substring(0, 8).toUpperCase();
        UUID org = UUID.randomUUID(), le = UUID.randomUUID();
        jdbc.update("insert into org.organization(id, code, name) values (?, ?, 'O')", org, "OI" + tag);
        jdbc.update("insert into org.legal_entity(id, organization_id, code, name) values (?, ?, ?, 'LE')", le, org, "LI" + tag);
        fa = factory(org, le, "FA" + tag);
        fb = factory(org, le, "FB" + tag);
        wa1 = warehouse(fa, "A1");
        wa2 = warehouse(fa, "A2");
        wb1 = warehouse(fb, "B1");
        item = UUID.randomUUID();
        jdbc.update("insert into item.item(id, code, name, kind, base_uom) values (?, ?, 'Iso item', 'RAW_MATERIAL', 'PCS')", item, "I" + tag + "X");
        jdbc.update("insert into item.item_factory(id, item_id, factory_id, active) values (?, ?, ?, true)", UUID.randomUUID(), item, fa);
        jdbc.update("insert into item.item_factory(id, item_id, factory_id, active) values (?, ?, ?, true)", UUID.randomUUID(), item, fb);
        adminOrg = TestUsers.create(jdbc, "SUPER_ADMIN", "ORG", null);
        mgrA = TestUsers.create(jdbc, "FACTORY_MANAGER", "FACTORY", fa);
        viewerA = TestUsers.create(jdbc, "VIEWER", "FACTORY", fa);
        whViewerA1 = TestUsers.create(jdbc, "VIEWER", "WAREHOUSE", wa1);
        mgrB = TestUsers.create(jdbc, "FACTORY_MANAGER", "FACTORY", fb);
        anyone = TestUsers.create(jdbc, "FACTORY_MANAGER", "FACTORY", fa);   // second manager of A (the approver)
        stock(fa, wa1, "5");
        stock(fa, wa2, "6");
        stock(fb, wb1, "7");
        adjA1 = submittedAdjustment(wa1);
        adjA2 = submittedAdjustment(wa2);
    }

    private UUID factory(UUID org, UUID le, String code) {
        UUID id = UUID.randomUUID();
        jdbc.update("insert into org.factory(id, organization_id, legal_entity_id, code, name) values (?, ?, ?, ?, 'F')", id, org, le, code);
        return id;
    }

    private UUID warehouse(UUID factory, String code) {
        UUID id = UUID.randomUUID();
        jdbc.update("insert into org.warehouse(id, factory_id, code, name) values (?, ?, ?, 'W')", id, factory, code);
        return id;
    }

    private void stock(UUID factory, UUID wh, String qty) {
        new TransactionTemplate(txm).executeWithoutResult(s -> posting.post(new PostingCommand(factory, wh, null, item, InventoryClass.RAW, MovementKind.ADJUST_IN,
                new BigDecimal(qty), "PCS", null, null, "TEST", UUID.randomUUID(), "1", null, null)));
    }

    private static String body(UUID wh, UUID item) {
        return "{\"warehouseId\":\"" + wh + "\",\"reason\":\"matrix\",\"lines\":[{\"itemId\":\"" + item + "\",\"qtyDelta\":1,\"uom\":\"PCS\"}]}";
    }

    private UUID submittedAdjustment(UUID wh) throws Exception {
        String json = mvc.perform(post("/api/v1/adjustments").header("Authorization", mgrA.bearer()).contentType(MediaType.APPLICATION_JSON).content(body(wh, item)))
                .andExpect(status().is(wh.equals(wa1) || wh.equals(wa2) ? 201 : 404)).andReturn().getResponse().getContentAsString();
        UUID id = UUID.fromString(json.replaceAll(".*?\"id\":\"([0-9a-f-]{36})\".*", "$1"));
        mvc.perform(post("/api/v1/adjustments/" + id + "/submit").header("Authorization", mgrA.bearer())).andExpect(status().isOk());
        return id;
    }

    private MockHttpServletRequestBuilder req(String method, String path, User u) {
        MockHttpServletRequestBuilder b = switch (method) {
            case "GET" -> get(path);
            case "PUT" -> put(path);
            default -> post(path);
        };
        b.contentType(MediaType.APPLICATION_JSON);
        if (u != null) b.header("Authorization", u.bearer());
        return b;
    }

    // ---------------------------------------------------------------- reads
    @Test void stockAndLedgerNeverLeakAcrossFactoriesOrWarehouses() throws Exception {
        for (String path : List.of("/api/v1/stock", "/api/v1/stock/ledger")) {
            mvc.perform(get(path).param("warehouseId", wb1.toString()).header("Authorization", mgrA.bearer())).andExpect(status().isOk()).andExpect(jsonPath("$", empty()));
            mvc.perform(get(path).param("warehouseId", wb1.toString()).header("Authorization", viewerA.bearer())).andExpect(jsonPath("$", empty()));
            mvc.perform(get(path).param("warehouseId", wa2.toString()).header("Authorization", whViewerA1.bearer())).andExpect(jsonPath("$", empty()));
            mvc.perform(get(path).param("warehouseId", wa1.toString()).header("Authorization", whViewerA1.bearer())).andExpect(jsonPath("$[*].warehouseId", hasItem(wa1.toString())));
            mvc.perform(get(path).param("warehouseId", wb1.toString()).header("Authorization", mgrB.bearer())).andExpect(jsonPath("$[*].warehouseId", hasItem(wb1.toString())));
            mvc.perform(get(path).param("itemId", item.toString()).header("Authorization", adminOrg.bearer()))
               .andExpect(jsonPath("$[*].warehouseId", hasItem(wa1.toString()))).andExpect(jsonPath("$[*].warehouseId", hasItem(wb1.toString())));
            mvc.perform(get(path).header("Authorization", mgrB.bearer())).andExpect(jsonPath("$[*].warehouseId", not(hasItem(wa1.toString()))));
        }
    }

    @Test void reservationsAreScopedAndPaginated() throws Exception {
        UUID woId = UUID.randomUUID(), lineId = UUID.randomUUID();
        UUID resWa1 = UUID.randomUUID(), resWa2 = UUID.randomUUID(), resWb1 = UUID.randomUUID();
        jdbc.update("insert into inv.reservation(id, factory_id, warehouse_id, item_id, qty_reserved, source_doc_type, source_doc_id, source_line_id) values (?, ?, ?, ?, 1, 'WORK_ORDER', ?, ?)", resWa1, fa, wa1, item, woId, lineId);
        jdbc.update("insert into inv.reservation(id, factory_id, warehouse_id, item_id, qty_reserved, source_doc_type, source_doc_id, source_line_id) values (?, ?, ?, ?, 1, 'WORK_ORDER', ?, ?)", resWa2, fa, wa2, item, woId, lineId);
        jdbc.update("insert into inv.reservation(id, factory_id, warehouse_id, item_id, qty_reserved, source_doc_type, source_doc_id, source_line_id) values (?, ?, ?, ?, 1, 'WORK_ORDER', ?, ?)", resWb1, fb, wb1, item, UUID.randomUUID(), UUID.randomUUID());

        mvc.perform(get("/api/v1/reservations").param("warehouseId", wb1.toString()).header("Authorization", mgrA.bearer())).andExpect(status().isOk()).andExpect(jsonPath("$", empty()));
        mvc.perform(get("/api/v1/reservations").param("warehouseId", wa2.toString()).header("Authorization", whViewerA1.bearer())).andExpect(status().isOk()).andExpect(jsonPath("$", empty()));
        mvc.perform(get("/api/v1/reservations").param("warehouseId", wa1.toString()).header("Authorization", whViewerA1.bearer()))
                .andExpect(status().isOk())
                .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.header().string("X-Total-Count", "1"))
                .andExpect(jsonPath("$[*].warehouseId", hasItem(wa1.toString())));
        mvc.perform(get("/api/v1/reservations").header("Authorization", mgrB.bearer())).andExpect(jsonPath("$[*].warehouseId", not(hasItem(wa1.toString()))));
        mvc.perform(get("/api/v1/reservations").param("itemId", item.toString()).header("Authorization", adminOrg.bearer()))
                .andExpect(jsonPath("$[*].warehouseId", hasItem(wa1.toString()))).andExpect(jsonPath("$[*].warehouseId", hasItem(wb1.toString())));
    }

    @Test void reconcileLotsAndSerialsAreScoped() throws Exception {
        mvc.perform(get("/api/v1/stock/reconcile").param("factoryId", fb.toString()).header("Authorization", mgrA.bearer())).andExpect(status().isNotFound());
        mvc.perform(get("/api/v1/stock/reconcile").param("factoryId", fa.toString()).header("Authorization", whViewerA1.bearer())).andExpect(status().isNotFound());
        mvc.perform(get("/api/v1/stock/reconcile").param("factoryId", fa.toString()).header("Authorization", mgrA.bearer())).andExpect(status().isOk());
        mvc.perform(get("/api/v1/lots").header("Authorization", mgrB.bearer())).andExpect(status().isOk());
        mvc.perform(get("/api/v1/serials").header("Authorization", mgrB.bearer())).andExpect(status().isOk());
    }

    @Test void adjustmentReadsAreScoped() throws Exception {
        mvc.perform(get("/api/v1/adjustments/" + adjA1).header("Authorization", mgrB.bearer())).andExpect(status().isNotFound());
        mvc.perform(get("/api/v1/adjustments/" + adjA2).header("Authorization", whViewerA1.bearer())).andExpect(status().isNotFound());
        mvc.perform(get("/api/v1/adjustments/" + adjA1).header("Authorization", whViewerA1.bearer())).andExpect(status().isOk());
        mvc.perform(get("/api/v1/adjustments").header("Authorization", mgrB.bearer())).andExpect(jsonPath("$[*].id", not(hasItem(adjA1.toString()))));
        mvc.perform(get("/api/v1/adjustments").header("Authorization", whViewerA1.bearer()))
           .andExpect(jsonPath("$[*].id", hasItem(adjA1.toString()))).andExpect(jsonPath("$[*].id", not(hasItem(adjA2.toString()))));
        mvc.perform(get("/api/v1/adjustments").header("Authorization", adminOrg.bearer())).andExpect(jsonPath("$[*].id", hasItem(adjA2.toString())));
    }

    // ---------------------------------------------------------------- writes: other scope => 404, no permission => 403
    @Test void adjustmentWritesFromAnotherScopeAre404() throws Exception {
        for (String action : List.of("submit", "approve", "cancel")) {
            mvc.perform(req("POST", "/api/v1/adjustments/" + adjA1 + "/" + action, mgrB)).andExpect(status().isNotFound());
        }
        mvc.perform(req("POST", "/api/v1/adjustments/" + adjA1 + "/reject", mgrB).content("{\"note\":\"x\"}")).andExpect(status().isNotFound());
        mvc.perform(req("PUT", "/api/v1/adjustments/" + adjA1, mgrB).content(body(wa1, item))).andExpect(status().isNotFound());
        mvc.perform(req("POST", "/api/v1/adjustments", mgrB).content(body(wa1, item))).andExpect(status().isNotFound());
    }

    @Test void viewersCannotWriteInTheirOwnScopeEither() throws Exception {
        for (User viewer : List.of(viewerA, whViewerA1)) {
            for (String action : List.of("submit", "approve", "cancel")) {
                mvc.perform(req("POST", "/api/v1/adjustments/" + adjA1 + "/" + action, viewer)).andExpect(status().isForbidden());
            }
            mvc.perform(req("POST", "/api/v1/adjustments/" + adjA1 + "/reject", viewer).content("{\"note\":\"x\"}")).andExpect(status().isForbidden());
            mvc.perform(req("PUT", "/api/v1/adjustments/" + adjA1, viewer).content(body(wa1, item))).andExpect(status().isForbidden());
            mvc.perform(req("POST", "/api/v1/adjustments", viewer).content(body(wa1, item))).andExpect(status().isForbidden());
        }
    }

    @Test void aWarehouseScopedUserCannotTouchASiblingWarehouse() throws Exception {
        for (String action : List.of("submit", "approve", "cancel")) {
            mvc.perform(req("POST", "/api/v1/adjustments/" + adjA2 + "/" + action, whViewerA1)).andExpect(status().is(403));
        }
    }

    @Test void everyEndpointRequiresAuthentication() throws Exception {
        List<String[]> endpoints = List.of(
                new String[] {"GET", "/api/v1/stock"}, new String[] {"GET", "/api/v1/stock/ledger"}, new String[] {"GET", "/api/v1/stock/reconcile?factoryId=" + fa},
                new String[] {"GET", "/api/v1/lots"}, new String[] {"GET", "/api/v1/serials"}, new String[] {"GET", "/api/v1/reservations"}, new String[] {"GET", "/api/v1/adjustments"},
                new String[] {"GET", "/api/v1/adjustments/" + adjA1}, new String[] {"POST", "/api/v1/adjustments"}, new String[] {"PUT", "/api/v1/adjustments/" + adjA1},
                new String[] {"POST", "/api/v1/adjustments/" + adjA1 + "/submit"}, new String[] {"POST", "/api/v1/adjustments/" + adjA1 + "/approve"},
                new String[] {"POST", "/api/v1/adjustments/" + adjA1 + "/reject"}, new String[] {"POST", "/api/v1/adjustments/" + adjA1 + "/cancel"});
        for (String[] e : endpoints) {
            mvc.perform(req(e[0], e[1], null)).andExpect(status().isUnauthorized());
        }
    }
}

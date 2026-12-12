package com.pms.procurement;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.hasItem;
import static org.hamcrest.Matchers.hasSize;
import static org.hamcrest.Matchers.matchesPattern;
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
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;

@AutoConfigureMockMvc
@Import(TestDecoderConfig.class)
class PurchaseOrderApiIT extends PostgresIT {

    @Autowired MockMvc mvc;
    @Autowired JdbcTemplate jdbc;

    UUID fa, fb, supplier, inactiveSupplier, plain, notActivated, inactiveItem;
    User buyer, approver, viewerA, mgrB, whOnlyA;

    @BeforeEach
    void fixture() {
        String tag = UUID.randomUUID().toString().substring(0, 8).toUpperCase();
        UUID org = UUID.randomUUID(), le = UUID.randomUUID();
        jdbc.update("insert into org.organization(id, code, name) values (?, ?, 'O')", org, "OP" + tag);
        jdbc.update("insert into org.legal_entity(id, organization_id, code, name) values (?, ?, ?, 'LE')", le, org, "LP" + tag);
        fa = factory(org, le, "PA" + tag);
        fb = factory(org, le, "PB" + tag);
        UUID wa = UUID.randomUUID();
        jdbc.update("insert into org.warehouse(id, factory_id, code, name) values (?, ?, 'W', 'W')", wa, fa);
        supplier = supplier("S" + tag, true);
        inactiveSupplier = supplier("I" + tag, false);
        plain = item("ACTIVE", true);
        notActivated = item("ACTIVE", false);
        inactiveItem = item("INACTIVE", true);
        buyer = TestUsers.create(jdbc, "FACTORY_MANAGER", "FACTORY", fa);
        approver = TestUsers.create(jdbc, "FACTORY_MANAGER", "FACTORY", fa);
        viewerA = TestUsers.create(jdbc, "VIEWER", "FACTORY", fa);
        mgrB = TestUsers.create(jdbc, "FACTORY_MANAGER", "FACTORY", fb);
        whOnlyA = TestUsers.create(jdbc, "FACTORY_MANAGER", "WAREHOUSE", wa);
    }

    private UUID factory(UUID org, UUID le, String code) {
        UUID id = UUID.randomUUID();
        jdbc.update("insert into org.factory(id, organization_id, legal_entity_id, code, name) values (?, ?, ?, ?, 'F')", id, org, le, code);
        return id;
    }

    private UUID supplier(String code, boolean active) {
        UUID id = UUID.randomUUID();
        jdbc.update("insert into proc.supplier(id, code, name, active) values (?, ?, 'Sup', ?)", id, code, active);
        return id;
    }

    private UUID item(String status, boolean activateInFa) {
        UUID id = UUID.randomUUID();
        jdbc.update("insert into item.item(id, code, name, kind, base_uom, status) values (?, ?, 'PO item', 'RAW_MATERIAL', 'KG', ?)", id, "P" + id.toString().substring(0, 10).toUpperCase(), status);
        if (activateInFa) jdbc.update("insert into item.item_factory(id, item_id, factory_id, active) values (?, ?, ?, true)", UUID.randomUUID(), id, fa);
        return id;
    }

    private static String line(UUID item, String qty, String uom) {
        return "{\"itemId\":\"" + item + "\",\"qty\":" + qty + ",\"uom\":\"" + uom + "\"}";
    }

    private String body(UUID factory, UUID supplier, String... lines) {
        return "{\"factoryId\":\"" + factory + "\",\"supplierId\":\"" + supplier + "\",\"currency\":\"idr\",\"lines\":[" + String.join(",", lines) + "]}";
    }

    private ResultActions createRaw(User u, String body) throws Exception {
        return mvc.perform(post("/api/v1/purchase-orders").header("Authorization", u.bearer()).contentType(MediaType.APPLICATION_JSON).content(body));
    }

    private UUID create(User u, String body) throws Exception {
        String json = createRaw(u, body).andExpect(status().isCreated()).andReturn().getResponse().getContentAsString();
        return UUID.fromString(json.replaceAll(".*?\"id\":\"([0-9a-f-]{36})\".*", "$1"));
    }

    private ResultActions act(User u, UUID id, String action, String json) throws Exception {
        var req = post("/api/v1/purchase-orders/" + id + "/" + action).header("Authorization", u.bearer());
        return json == null ? mvc.perform(req) : mvc.perform(req.contentType(MediaType.APPLICATION_JSON).content(json));
    }

    private UUID submitted() throws Exception {
        UUID id = create(buyer, body(fa, supplier, line(plain, "10", "KG")));
        act(buyer, id, "submit", null).andExpect(status().isOk());
        return id;
    }

    private String statusOf(UUID id) { return jdbc.queryForObject("select status from proc.purchase_order where id = ?", String.class, id); }

    @Test void creatingWithTheSameIdempotencyKeyTwiceGivesOnePurchaseOrder() throws Exception {
        UUID key = UUID.randomUUID();
        String body = body(fa, supplier, line(plain, "10", "KG"));
        mvc.perform(post("/api/v1/purchase-orders").header("Authorization", buyer.bearer()).header("Idempotency-Key", key).contentType(MediaType.APPLICATION_JSON).content(body))
           .andExpect(status().isCreated()).andExpect(jsonPath("$.duplicate").value(false));
        mvc.perform(post("/api/v1/purchase-orders").header("Authorization", buyer.bearer()).header("Idempotency-Key", key).contentType(MediaType.APPLICATION_JSON).content(body))
           .andExpect(status().isOk()).andExpect(jsonPath("$.duplicate").value(true));
        assertThat(jdbc.queryForObject("select count(*) from proc.purchase_order where command_id = ?", Integer.class, key)).isEqualTo(1);
        // the replay did not burn a document number
        UUID next = create(buyer, body);
        assertThat(jdbc.queryForObject("select no from proc.purchase_order where id = ?", String.class, next)).endsWith("/0002");
        // someone else reusing the key, or the same key for another supplier, is a conflict
        mvc.perform(post("/api/v1/purchase-orders").header("Authorization", approver.bearer()).header("Idempotency-Key", key).contentType(MediaType.APPLICATION_JSON).content(body)).andExpect(status().isConflict());
        mvc.perform(post("/api/v1/purchase-orders").header("Authorization", buyer.bearer()).header("Idempotency-Key", key).contentType(MediaType.APPLICATION_JSON)
                .content(body(fa, inactiveSupplier, line(plain, "10", "KG")))).andExpect(status().isConflict());
    }

    @Test void happyPathDraftSubmitApprove() throws Exception {
        UUID id = create(buyer, body(fa, supplier, line(plain, "10", "kg")));
        mvc.perform(get("/api/v1/purchase-orders/" + id).header("Authorization", viewerA.bearer())).andExpect(status().isOk())
           .andExpect(jsonPath("$.no", matchesPattern("PO/.+/\\d{2}/\\d{4}/\\d{4}"))).andExpect(jsonPath("$.status").value("DRAFT"))
           .andExpect(jsonPath("$.currency").value("IDR")).andExpect(jsonPath("$.lines[0].uom").value("KG")).andExpect(jsonPath("$.lines[0].receivedQty").value(0));
        act(buyer, id, "submit", null).andExpect(jsonPath("$.status").value("SUBMITTED"));
        act(approver, id, "approve", "{\"note\":\"ok\"}").andExpect(status().isOk()).andExpect(jsonPath("$.status").value("APPROVED")).andExpect(jsonPath("$.approvedBy").value(approver.profileId().toString()));
        mvc.perform(get("/api/v1/purchase-orders").param("status", "APPROVED").header("Authorization", viewerA.bearer())).andExpect(jsonPath("$[*].id", hasItem(id.toString())));
        assertThat(jdbc.queryForObject("select count(*) from audit.audit_log where entity_id = ? and action in ('PO_CREATED','PO_SUBMITTED','PO_APPROVED')", Integer.class, id)).isEqualTo(3);
    }

    @Test void fourEyesSubmitterCannotApproveOrReject() throws Exception {
        UUID id = submitted();
        act(buyer, id, "approve", null).andExpect(status().isForbidden());
        act(buyer, id, "reject", "{\"note\":\"x\"}").andExpect(status().isForbidden());
        assertThat(statusOf(id)).isEqualTo("SUBMITTED");
    }

    @Test void onlyTheCreatorEditsSubmitsAndCancels() throws Exception {
        UUID id = create(buyer, body(fa, supplier, line(plain, "10", "KG")));
        act(approver, id, "submit", null).andExpect(status().isForbidden());
        act(approver, id, "cancel", null).andExpect(status().isForbidden());
        mvc.perform(put("/api/v1/purchase-orders/" + id).header("Authorization", approver.bearer()).contentType(MediaType.APPLICATION_JSON)
                .content(body(fa, supplier, line(plain, "3", "KG")))).andExpect(status().isForbidden());
        mvc.perform(put("/api/v1/purchase-orders/" + id).header("Authorization", buyer.bearer()).contentType(MediaType.APPLICATION_JSON)
                .content(body(fa, supplier, line(plain, "3", "KG"), line(plain, "4", "KG")))).andExpect(status().isOk()).andExpect(jsonPath("$.lines", hasSize(2)));
    }

    @Test void editsAreRejectedOnceSubmitted() throws Exception {
        UUID id = submitted();
        mvc.perform(put("/api/v1/purchase-orders/" + id).header("Authorization", buyer.bearer()).contentType(MediaType.APPLICATION_JSON)
                .content(body(fa, supplier, line(plain, "3", "KG")))).andExpect(status().isConflict());
    }

    @Test void invalidDocumentsAreRejectedWhenSaved() throws Exception {
        createRaw(buyer, body(fa, inactiveSupplier, line(plain, "1", "KG"))).andExpect(status().isUnprocessableEntity()).andExpect(jsonPath("$.message", containsString("inactive")));
        createRaw(buyer, body(fa, supplier, line(notActivated, "1", "KG"))).andExpect(status().isUnprocessableEntity()).andExpect(jsonPath("$.message", containsString("Line 1")));
        createRaw(buyer, body(fa, supplier, line(inactiveItem, "1", "KG"))).andExpect(status().isUnprocessableEntity());
        createRaw(buyer, body(fa, supplier, line(plain, "1", "PCS"))).andExpect(status().isUnprocessableEntity());
        createRaw(buyer, body(fa, supplier, line(plain, "0", "KG"))).andExpect(status().isUnprocessableEntity());
        createRaw(buyer, body(fa, supplier, line(plain, "-1", "KG"))).andExpect(status().isUnprocessableEntity());
        createRaw(buyer, body(fa, UUID.randomUUID(), line(plain, "1", "KG"))).andExpect(status().isUnprocessableEntity());
        createRaw(buyer, body(fa, supplier)).andExpect(status().isBadRequest());
        createRaw(buyer, body(fa, supplier, "{\"itemId\":\"" + plain + "\",\"qty\":1,\"uom\":\"" + "K".repeat(11) + "\"}")).andExpect(status().isBadRequest());
        assertThat(jdbc.queryForObject("select count(*) from proc.purchase_order where factory_id = ?", Integer.class, fa)).isZero();
    }

    @Test void aSupplierDeactivatedAfterSavingBlocksSubmit() throws Exception {
        UUID id = create(buyer, body(fa, supplier, line(plain, "10", "KG")));
        jdbc.update("update proc.supplier set active = false where id = ?", supplier);
        act(buyer, id, "submit", null).andExpect(status().isUnprocessableEntity());
        assertThat(statusOf(id)).isEqualTo("DRAFT");
    }

    @Test void rejectNeedsANoteAndEndsTheDocument() throws Exception {
        UUID id = submitted();
        act(approver, id, "reject", "{\"note\":\"\"}").andExpect(status().isBadRequest());
        act(approver, id, "reject", "{\"note\":\"too much\"}").andExpect(status().isOk()).andExpect(jsonPath("$.status").value("REJECTED")).andExpect(jsonPath("$.decisionNote").value("too much"));
        act(approver, id, "approve", null).andExpect(status().isConflict());
    }

    @Test void scopeAndPermissionRules() throws Exception {
        createRaw(mgrB, body(fa, supplier, line(plain, "1", "KG"))).andExpect(status().isNotFound());
        createRaw(viewerA, body(fa, supplier, line(plain, "1", "KG"))).andExpect(status().isForbidden());
        createRaw(whOnlyA, body(fa, supplier, line(plain, "1", "KG"))).andExpect(status().isNotFound());
        UUID id = submitted();
        act(mgrB, id, "approve", null).andExpect(status().isNotFound());
        act(viewerA, id, "approve", null).andExpect(status().isForbidden());
        mvc.perform(get("/api/v1/purchase-orders/" + id).header("Authorization", mgrB.bearer())).andExpect(status().isNotFound());
        mvc.perform(get("/api/v1/purchase-orders").header("Authorization", mgrB.bearer())).andExpect(jsonPath("$[*].id", not(hasItem(id.toString()))));
    }

    @Test void cancelRules() throws Exception {
        UUID id = submitted();
        act(approver, id, "approve", null).andExpect(status().isOk());
        jdbc.update("update proc.purchase_order_line set received_qty = 1, received_base = 1 where po_id = ?", id);
        act(buyer, id, "cancel", null).andExpect(status().isConflict()).andExpect(jsonPath("$.message", containsString("close")));
        jdbc.update("update proc.purchase_order_line set received_qty = 0, received_base = 0 where po_id = ?", id);
        act(buyer, id, "cancel", null).andExpect(status().isOk()).andExpect(jsonPath("$.status").value("CANCELLED"));
        act(buyer, id, "cancel", null).andExpect(status().isConflict());
    }

    @Test void closeOnlyFromPartial() throws Exception {
        UUID id = submitted();
        act(approver, id, "approve", null);
        act(buyer, id, "close", null).andExpect(status().isConflict());
        jdbc.update("update proc.purchase_order set status = 'PARTIAL' where id = ?", id);
        act(buyer, id, "close", null).andExpect(status().isOk()).andExpect(jsonPath("$.status").value("CLOSED"));
        act(viewerA, id, "close", null).andExpect(status().isForbidden());
    }

    @Test void concurrentDoubleApproveHasOneWinner() throws Exception {
        UUID id = submitted();
        User second = TestUsers.create(jdbc, "FACTORY_MANAGER", "FACTORY", fa);
        ExecutorService pool = Executors.newFixedThreadPool(2);
        try {
            Callable<Integer> a = () -> act(approver, id, "approve", null).andReturn().getResponse().getStatus();
            Callable<Integer> b = () -> act(second, id, "approve", null).andReturn().getResponse().getStatus();
            Future<Integer> fa1 = pool.submit(a), fb1 = pool.submit(b);
            assertThat(java.util.List.of(fa1.get(), fb1.get())).containsExactlyInAnyOrder(200, 409);
        } finally {
            pool.shutdownNow();
        }
        assertThat(statusOf(id)).isEqualTo("APPROVED");
    }
}

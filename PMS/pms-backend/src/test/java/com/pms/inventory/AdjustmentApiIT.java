package com.pms.inventory;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.hasItem;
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
import java.math.BigDecimal;
import java.util.UUID;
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
class AdjustmentApiIT extends PostgresIT {

    @Autowired MockMvc mvc;
    @Autowired JdbcTemplate jdbc;

    UUID fa, fb, wa1, wa2, wb1, binA1, binA2, plain, other, lotItem, serialItem;
    User creator, approver, viewerA, mgrB, whMgrA1;

    @BeforeEach
    void fixture() {
        String tag = UUID.randomUUID().toString().substring(0, 8).toUpperCase();
        UUID org = UUID.randomUUID(), le = UUID.randomUUID();
        jdbc.update("insert into org.organization(id, code, name) values (?, ?, 'O')", org, "OA" + tag);
        jdbc.update("insert into org.legal_entity(id, organization_id, code, name) values (?, ?, ?, 'LE')", le, org, "LA" + tag);
        fa = factory(org, le, "FA" + tag);
        fb = factory(org, le, "FB" + tag);
        wa1 = warehouse(fa, "A1");
        wa2 = warehouse(fa, "A2");
        wb1 = warehouse(fb, "B1");
        binA1 = UUID.randomUUID();
        binA2 = UUID.randomUUID();
        jdbc.update("insert into org.bin(id, warehouse_id, code) values (?, ?, 'BIN1')", binA1, wa1);
        jdbc.update("insert into org.bin(id, warehouse_id, code) values (?, ?, 'BIN2')", binA2, wa2);
        plain = item(false, false);
        other = item(false, false);
        lotItem = item(true, false);
        serialItem = item(false, true);
        creator = TestUsers.create(jdbc, "FACTORY_MANAGER", "FACTORY", fa);
        approver = TestUsers.create(jdbc, "FACTORY_MANAGER", "FACTORY", fa);
        viewerA = TestUsers.create(jdbc, "VIEWER", "FACTORY", fa);
        mgrB = TestUsers.create(jdbc, "FACTORY_MANAGER", "FACTORY", fb);
        whMgrA1 = TestUsers.create(jdbc, "FACTORY_MANAGER", "WAREHOUSE", wa1);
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

    private UUID item(boolean lot, boolean serial) {
        UUID id = UUID.randomUUID();
        jdbc.update("insert into item.item(id, code, name, kind, base_uom, is_lot_tracked, is_serial_tracked) values (?, ?, 'Adj item', 'FINISHED_GOOD', 'PCS', ?, ?)",
                id, "A" + id.toString().substring(0, 10).toUpperCase(), lot, serial);
        jdbc.update("insert into item.item_factory(id, item_id, factory_id, active) values (?, ?, ?, true)", UUID.randomUUID(), id, fa);
        jdbc.update("insert into item.item_factory(id, item_id, factory_id, active) values (?, ?, ?, true)", UUID.randomUUID(), id, fb);
        return id;
    }

    private static String line(UUID item, String qty, String extra) {
        return "{\"itemId\":\"" + item + "\",\"qtyDelta\":" + qty + ",\"uom\":\"PCS\"" + (extra == null ? "" : "," + extra) + "}";
    }

    private static String body(UUID warehouse, String reason, String... lines) {
        return "{\"warehouseId\":\"" + warehouse + "\",\"reason\":\"" + reason + "\",\"lines\":[" + String.join(",", lines) + "]}";
    }

    private ResultActions createRaw(User u, String body) throws Exception {
        return mvc.perform(post("/api/v1/adjustments").header("Authorization", u.bearer()).contentType(MediaType.APPLICATION_JSON).content(body));
    }

    private UUID create(User u, String body) throws Exception {
        String json = createRaw(u, body).andExpect(status().isCreated()).andReturn().getResponse().getContentAsString();
        return UUID.fromString(json.replaceAll(".*?\"id\":\"([0-9a-f-]{36})\".*", "$1"));
    }

    private ResultActions act(User u, UUID id, String action, String json) throws Exception {
        var req = post("/api/v1/adjustments/" + id + "/" + action).header("Authorization", u.bearer());
        return json == null ? mvc.perform(req) : mvc.perform(req.contentType(MediaType.APPLICATION_JSON).content(json));
    }

    private UUID submitted(String... lines) throws Exception {
        UUID id = create(creator, body(wa1, "count correction", lines));
        act(creator, id, "submit", null).andExpect(status().isOk());
        return id;
    }

    private BigDecimal stock(UUID item) {
        var rows = jdbc.queryForList("select sum(qty_on_hand) from inv.stock_balance where item_id = ?", BigDecimal.class, item);
        return rows.isEmpty() || rows.get(0) == null ? BigDecimal.ZERO : rows.get(0);
    }

    private int ledger(UUID id) { return jdbc.queryForObject("select count(*) from inv.stock_ledger where source_doc_id = ?", Integer.class, id); }
    private String statusOf(UUID id) { return jdbc.queryForObject("select status from inv.adjustment where id = ?", String.class, id); }

    @Test void happyPathCreateSubmitApproveByAnotherPersonPostsTheStock() throws Exception {
        UUID id = create(creator, body(wa1, "opening count", line(plain, "5", "\"binId\":\"" + binA1 + "\"")));
        act(creator, id, "submit", null).andExpect(status().isOk()).andExpect(jsonPath("$.status").value("SUBMITTED"));
        act(approver, id, "approve", "{\"note\":\"checked\"}").andExpect(status().isOk()).andExpect(jsonPath("$.status").value("POSTED"))
           .andExpect(jsonPath("$.approvedBy").value(approver.profileId().toString()));
        assertThat(stock(plain).compareTo(new BigDecimal("5"))).isZero();
        assertThat(jdbc.queryForObject("select count(*) from inv.stock_ledger where source_doc_id = ? and source_doc_type = 'ADJUSTMENT' and movement_kind = 'ADJUST_IN'", Integer.class, id)).isEqualTo(1);
        mvc.perform(get("/api/v1/adjustments/" + id).header("Authorization", viewerA.bearer())).andExpect(status().isOk())
           .andExpect(jsonPath("$.no", matchesPattern("ADJ/.+/\\d{2}/\\d{4}/\\d{4}"))).andExpect(jsonPath("$.lines[0].qtyDelta").value(5));
    }

    @Test void nobodyApprovesTheirOwnAdjustment() throws Exception {
        UUID id = submitted(line(plain, "5", null));
        act(creator, id, "approve", null).andExpect(status().isForbidden());
        assertThat(statusOf(id)).isEqualTo("SUBMITTED");
        assertThat(ledger(id)).isZero();
    }

    @Test void rejectNeedsANoteAndPostsNothing() throws Exception {
        UUID id = submitted(line(plain, "5", null));
        act(approver, id, "reject", "{\"note\":\"\"}").andExpect(status().isBadRequest());
        act(approver, id, "reject", "{\"note\":\"wrong count\"}").andExpect(status().isOk()).andExpect(jsonPath("$.status").value("REJECTED"));
        assertThat(ledger(id)).isZero();
        act(approver, id, "approve", null).andExpect(status().isConflict());
    }

    @Test void aFailingLineRollsBackTheWholeApprovalIncludingEarlierLines() throws Exception {
        UUID id = submitted(line(plain, "5", null), line(other, "-100", null));
        act(approver, id, "approve", null).andExpect(status().isUnprocessableEntity()).andExpect(jsonPath("$.message", containsString("Line 2")));
        assertThat(statusOf(id)).isEqualTo("SUBMITTED");
        assertThat(ledger(id)).isZero();
        assertThat(stock(plain).signum()).isZero();
    }

    @Test void approvingTwiceIs409AndDoesNotPostAgain() throws Exception {
        UUID id = submitted(line(plain, "5", null));
        act(approver, id, "approve", null).andExpect(status().isOk());
        act(approver, id, "approve", null).andExpect(status().isConflict());
        assertThat(stock(plain).compareTo(new BigDecimal("5"))).isZero();
        assertThat(ledger(id)).isEqualTo(1);
    }

    @Test void onlyTheCreatorEditsAndOnlyWhileDraft() throws Exception {
        UUID id = create(creator, body(wa1, "r", line(plain, "5", null)));
        mvc.perform(put("/api/v1/adjustments/" + id).header("Authorization", approver.bearer()).contentType(MediaType.APPLICATION_JSON).content(body(wa1, "hijack", line(plain, "9", null))))
           .andExpect(status().isForbidden());
        mvc.perform(put("/api/v1/adjustments/" + id).header("Authorization", creator.bearer()).contentType(MediaType.APPLICATION_JSON).content(body(wa1, "fixed", line(plain, "7", null))))
           .andExpect(status().isOk()).andExpect(jsonPath("$.reason").value("fixed")).andExpect(jsonPath("$.lines[0].qtyDelta").value(7));
        act(creator, id, "submit", null).andExpect(status().isOk());
        mvc.perform(put("/api/v1/adjustments/" + id).header("Authorization", creator.bearer()).contentType(MediaType.APPLICATION_JSON).content(body(wa1, "late", line(plain, "1", null))))
           .andExpect(status().isConflict());
        act(approver, id, "submit", null).andExpect(status().isForbidden());
    }

    @Test void adjustmentsOutsideTheCallersScopeAreInvisible() throws Exception {
        UUID id = submitted(line(plain, "5", null));
        mvc.perform(get("/api/v1/adjustments/" + id).header("Authorization", mgrB.bearer())).andExpect(status().isNotFound());
        mvc.perform(get("/api/v1/adjustments").header("Authorization", mgrB.bearer())).andExpect(status().isOk()).andExpect(jsonPath("$[*].id", not(hasItem(id.toString()))));
        act(mgrB, id, "approve", null).andExpect(status().isNotFound());
        createRaw(mgrB, body(wa1, "r", line(plain, "1", null))).andExpect(status().isNotFound());
        mvc.perform(get("/api/v1/adjustments").header("Authorization", approver.bearer())).andExpect(jsonPath("$[*].id", hasItem(id.toString())));
    }

    @Test void warehouseScopedManagersWorkOnlyInTheirWarehouse() throws Exception {
        UUID id = create(whMgrA1, body(wa1, "r", line(plain, "2", null)));
        UUID inA2 = create(creator, body(wa2, "r", line(plain, "2", null)));
        mvc.perform(get("/api/v1/adjustments/" + inA2).header("Authorization", whMgrA1.bearer())).andExpect(status().isNotFound());
        createRaw(whMgrA1, body(wa2, "r", line(plain, "1", null))).andExpect(status().isNotFound());
        mvc.perform(get("/api/v1/adjustments").header("Authorization", whMgrA1.bearer())).andExpect(jsonPath("$[*].id", hasItem(id.toString()))).andExpect(jsonPath("$[*].id", not(hasItem(inA2.toString()))));
    }

    @Test void viewersCanReadButNotCreateOrApprove() throws Exception {
        UUID id = submitted(line(plain, "5", null));
        createRaw(viewerA, body(wa1, "r", line(plain, "1", null))).andExpect(status().isForbidden());
        act(viewerA, id, "approve", null).andExpect(status().isForbidden());
        mvc.perform(get("/api/v1/adjustments/" + id).header("Authorization", viewerA.bearer())).andExpect(status().isOk());
    }

    @Test void lotAndSerialLinesWorkEndToEnd() throws Exception {
        UUID id = submitted(line(lotItem, "4", "\"lotNo\":\"LOT-1\""), line(serialItem, "2", "\"serials\":[\"S1\",\"S2\"]"));
        act(approver, id, "approve", null).andExpect(status().isOk());
        assertThat(jdbc.queryForObject("select qty_on_hand from inv.stock_balance b join inv.lot l on l.id = b.lot_id where b.item_id = ? and l.lot_no = 'LOT-1'", BigDecimal.class, lotItem).compareTo(new BigDecimal("4"))).isZero();
        assertThat(jdbc.queryForObject("select count(*) from inv.serial_unit where item_id = ? and status = 'IN_STOCK'", Integer.class, serialItem)).isEqualTo(2);
    }

    @Test void invalidRequestsAreRejectedBeforeAnythingIsStored() throws Exception {
        createRaw(creator, body(wa1, "r")).andExpect(status().isBadRequest());
        createRaw(creator, "{\"warehouseId\":\"" + wa1 + "\",\"lines\":[" + line(plain, "1", null) + "]}").andExpect(status().isBadRequest());
        createRaw(creator, body(wa1, "r", line(plain, "0", null))).andExpect(status().is4xxClientError());
        createRaw(creator, body(wa1, "r", line(UUID.randomUUID(), "1", null))).andExpect(status().isUnprocessableEntity());
        createRaw(creator, body(wa1, "r", line(plain, "1", "\"binId\":\"" + binA2 + "\""))).andExpect(status().isUnprocessableEntity());
        assertThat(jdbc.queryForObject("select count(*) from inv.adjustment where warehouse_id = ?", Integer.class, wa1)).isZero();
    }

    @Test void linesThatBreakPostingRulesAreRejectedWhenCreatedNotOnlyWhenApproved() throws Exception {
        UUID inactive = item(false, false);
        jdbc.update("update item.item_factory set active = false where item_id = ? and factory_id = ?", inactive, fa);
        createRaw(creator, body(wa1, "r", line(lotItem, "4", null))).andExpect(status().isUnprocessableEntity());
        createRaw(creator, body(wa1, "r", line(plain, "4", "\"lotNo\":\"X\""))).andExpect(status().isUnprocessableEntity());
        createRaw(creator, body(wa1, "r", line(serialItem, "3", "\"serials\":[\"A\"]"))).andExpect(status().isUnprocessableEntity());
        createRaw(creator, body(wa1, "r", line(serialItem, "1.5", "\"serials\":[\"A\"]"))).andExpect(status().isUnprocessableEntity());
        createRaw(creator, body(wa1, "r", line(inactive, "1", null))).andExpect(status().isUnprocessableEntity());
        createRaw(creator, body(wa1, "r", "{\"itemId\":\"" + plain + "\",\"qtyDelta\":1,\"uom\":\"NOPE\"}")).andExpect(status().isUnprocessableEntity());
        createRaw(creator, body(wa1, "r", line(lotItem, "1", "\"lotNo\":\"" + "L".repeat(61) + "\""))).andExpect(status().isBadRequest());
        createRaw(creator, body(wa1, "r", line(serialItem, "1", "\"serials\":[\"" + "S".repeat(101) + "\"]"))).andExpect(status().isBadRequest());
        assertThat(jdbc.queryForObject("select count(*) from inv.adjustment where warehouse_id = ?", Integer.class, wa1)).isZero();
    }

    @Test void editsAndSubmitAreValidatedToo() throws Exception {
        UUID id = create(creator, body(wa1, "r", line(plain, "5", null)));
        mvc.perform(put("/api/v1/adjustments/" + id).header("Authorization", creator.bearer()).contentType(MediaType.APPLICATION_JSON).content(body(wa1, "r", line(lotItem, "4", null))))
           .andExpect(status().isUnprocessableEntity());
        assertThat(jdbc.queryForObject("select item_id from inv.adjustment_line where adjustment_id = ?", UUID.class, id)).isEqualTo(plain);
        jdbc.update("update item.item_factory set active = false where item_id = ? and factory_id = ?", plain, fa);
        act(creator, id, "submit", null).andExpect(status().isUnprocessableEntity());
        assertThat(statusOf(id)).isEqualTo("DRAFT");
    }

    @Test void cancelledAdjustmentsCannotBeApproved() throws Exception {
        UUID id = submitted(line(plain, "5", null));
        act(approver, id, "cancel", null).andExpect(status().isForbidden());
        act(creator, id, "cancel", null).andExpect(status().isOk()).andExpect(jsonPath("$.status").value("CANCELLED"));
        act(approver, id, "approve", null).andExpect(status().isConflict());
        assertThat(ledger(id)).isZero();
    }

    @Test void everyTransitionIsAudited() throws Exception {
        UUID id = submitted(line(plain, "5", null));
        act(approver, id, "approve", null).andExpect(status().isOk());
        for (String action : new String[] {"ADJUSTMENT_CREATED", "ADJUSTMENT_SUBMITTED", "ADJUSTMENT_APPROVED", "ADJUSTMENT_POSTED"}) {
            assertThat(jdbc.queryForObject("select count(*) from audit.audit_log where action = ? and entity_id = ?", Integer.class, action, id)).as(action).isEqualTo(1);
        }
    }
}

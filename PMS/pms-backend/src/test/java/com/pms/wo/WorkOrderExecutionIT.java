package com.pms.wo;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.empty;
import static org.hamcrest.Matchers.hasSize;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.pms.inventory.InventoryClass;
import com.pms.inventory.InventoryPostingService;
import com.pms.inventory.LotSpec;
import com.pms.inventory.MovementKind;
import com.pms.inventory.PostingCommand;
import com.pms.support.PostgresIT;
import com.pms.support.TestDecoderConfig;
import com.pms.support.TestUsers;
import com.pms.support.TestUsers.User;
import java.math.BigDecimal;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.Executors;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.transaction.support.TransactionTemplate;

@AutoConfigureMockMvc
@Import(TestDecoderConfig.class)
class WorkOrderExecutionIT extends PostgresIT {

    @Autowired MockMvc mvc;
    @Autowired JdbcTemplate jdbc;
    @Autowired InventoryPostingService posting;
    @Autowired TransactionTemplate tx;

    UUID fa, fb, whA, whB, binA, fg, fgLot, rm1, rmLot;
    User mgrA, mgrB, viewerA;

    @BeforeEach
    void fixture() {
        String tag = UUID.randomUUID().toString().substring(0, 8).toUpperCase();
        UUID org = UUID.randomUUID(), le = UUID.randomUUID();
        jdbc.update("insert into org.organization(id, code, name) values (?, ?, 'O')", org, "OX" + tag);
        jdbc.update("insert into org.legal_entity(id, organization_id, code, name) values (?, ?, ?, 'LE')", le, org, "LX" + tag);
        fa = factory(org, le, "FA" + tag);
        fb = factory(org, le, "FB" + tag);
        whA = warehouse(fa, "WA");
        whB = warehouse(fb, "WB");
        binA = UUID.randomUUID();
        jdbc.update("insert into org.bin(id, warehouse_id, code) values (?, ?, 'BIN1')", binA, whA);
        fg = item("FINISHED_GOOD", false);
        fgLot = item("FINISHED_GOOD", true);
        rm1 = item("RAW_MATERIAL", false);
        rmLot = item("RAW_MATERIAL", true);
        mgrA = TestUsers.create(jdbc, "FACTORY_MANAGER", "FACTORY", fa);
        mgrB = TestUsers.create(jdbc, "FACTORY_MANAGER", "FACTORY", fb);
        viewerA = TestUsers.create(jdbc, "VIEWER", "FACTORY", fa);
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

    private UUID item(String kind, boolean lotTracked) {
        UUID id = UUID.randomUUID();
        jdbc.update("insert into item.item(id, code, name, kind, base_uom, is_lot_tracked) values (?, ?, 'Exec item', ?, 'PCS', ?)", id, "X" + id.toString().substring(0, 10).toUpperCase(), kind, lotTracked);
        jdbc.update("insert into item.item_factory(id, item_id, factory_id, active) values (?, ?, ?, true)", UUID.randomUUID(), id, fa);
        return id;
    }

    /** Receives stock into factory A's warehouse through the real posting service; returns the lot id (null for untracked items). */
    private UUID stock(UUID item, String qty, String lotNo) {
        return tx.execute(s -> posting.post(new PostingCommand(fa, whA, binA, item, InventoryClass.RAW, MovementKind.RECEIPT, new BigDecimal(qty), "PCS",
                lotNo == null ? null : new LotSpec(lotNo, null, null, null), null, "TEST_RECEIPT", UUID.randomUUID(), "1", UUID.randomUUID(), null)).lotId());
    }

    private void approvedBom(UUID item, Object[]... lines) {
        UUID bom = UUID.randomUUID(), version = UUID.randomUUID();
        jdbc.update("insert into bom.bom(id, item_id) values (?, ?)", bom, item);
        jdbc.update("insert into bom.bom_version(id, bom_id, version_no, base_qty, base_uom, yield_pct) values (?, ?, 1, 1, 'PCS', 100)", version, bom);
        int no = 1;
        for (Object[] l : lines) {
            jdbc.update("insert into bom.bom_line(bom_version_id, line_no, component_item_id, qty_per_base, uom, scrap_pct) values (?, ?, ?, ?::numeric, 'PCS', 0)", version, no++, l[0], l[1]);
        }
        jdbc.update("update bom.bom_version set status = 'APPROVED' where id = ?", version);
        jdbc.update("update bom.bom set current_version_id = ? where id = ?", version, bom);
    }

    /** A released work order for `product` planned at `qty`; requirement lines follow the BOM (line 1 = rm1 x2, line 2 = rmLot x1). */
    private UUID releasedWo(UUID product, String qty, boolean withOutputWarehouse) throws Exception {
        approvedBom(product, new Object[]{rm1, "2"}, new Object[]{rmLot, "1"});
        String extra = withOutputWarehouse ? ",\"outputWarehouseId\":\"" + whA + "\"" : "";
        String json = mvc.perform(post("/api/v1/work-orders").header("Authorization", mgrA.bearer()).contentType(MediaType.APPLICATION_JSON)
                .content("{\"factoryId\":\"" + fa + "\",\"itemId\":\"" + product + "\",\"plannedQty\":" + qty + ",\"uom\":\"PCS\"" + extra + "}"))
                .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString();
        UUID id = UUID.fromString(json.replaceAll(".*?\"id\":\"([0-9a-f-]{36})\".*", "$1"));
        mvc.perform(post("/api/v1/work-orders/" + id + "/release").header("Authorization", mgrA.bearer())).andExpect(status().isOk());
        return id;
    }

    private static String ln(int lineNo, String qty, UUID bin, UUID lot, String reason) {
        return "{\"lineNo\":" + lineNo + ",\"qty\":" + qty + (bin == null ? "" : ",\"binId\":\"" + bin + "\"") + (lot == null ? "" : ",\"lotId\":\"" + lot + "\"")
                + (reason == null ? "" : ",\"reasonCode\":\"" + reason + "\"") + "}";
    }

    private static String whBody(UUID wh, String... lines) { return "{\"warehouseId\":\"" + wh + "\",\"lines\":[" + String.join(",", lines) + "]}"; }
    private static String useBody(String... lines) { return "{\"lines\":[" + String.join(",", lines) + "]}"; }

    private ResultActions exec(User u, UUID wo, String path, UUID key, String body) throws Exception {
        return mvc.perform(post("/api/v1/work-orders/" + wo + "/" + path).header("Authorization", u.bearer()).header("Idempotency-Key", key.toString())
                .contentType(MediaType.APPLICATION_JSON).content(body));
    }

    private ResultActions exec(UUID wo, String path, String body) throws Exception { return exec(mgrA, wo, path, UUID.randomUUID(), body); }

    private BigDecimal onHand(UUID item, String cls) {
        BigDecimal v = jdbc.queryForObject("select coalesce(sum(qty_on_hand), 0) from inv.stock_balance where item_id = ? and inventory_class = ?", BigDecimal.class, item, cls);
        return v == null ? BigDecimal.ZERO : v;
    }

    private int ledgerCount(UUID wo, String kind) {
        return jdbc.queryForObject("select count(*) from inv.stock_ledger where correlation_id = ? and movement_kind = ?", Integer.class, wo, kind);
    }

    private String statusOf(UUID wo) { return jdbc.queryForObject("select status from wo.work_order where id = ?", String.class, wo); }

    // ---------------------------------------------------------------- end to end
    @Test void issueConsumeReturnOutputCompleteAndTraceEndToEnd() throws Exception {
        stock(rm1, "50", null);
        UUID l1 = stock(rmLot, "20", "RM-L1"), l2 = stock(rmLot, "20", "RM-L2");
        UUID wo = releasedWo(fg, "10", true); // rm1 x20, rmLot x10

        exec(wo, "issues", whBody(whA, ln(1, "20", binA, null, null), ln(2, "6", binA, l1, null), ln(2, "4", binA, l2, null))).andExpect(status().isOk())
           .andExpect(jsonPath("$.duplicate").value(false)).andExpect(jsonPath("$.workOrder.status").value("IN_PROGRESS"))
           .andExpect(jsonPath("$.workOrder.requirements[0].issuedQty").value(20)).andExpect(jsonPath("$.workOrder.requirements[1].issuedQty").value(10))
           .andExpect(jsonPath("$.movements", hasSize(3))).andExpect(jsonPath("$.movements[0].docNo", containsString("WOISS/")));
        assertThat(onHand(rm1, "RAW")).isEqualByComparingTo("30");
        assertThat(ledgerCount(wo, "ISSUE_TO_WO")).isEqualTo(3);

        exec(wo, "consumptions", useBody(ln(1, "18", null, null, null), ln(2, "6", null, l1, null), ln(2, "3", null, l2, null))).andExpect(status().isOk())
           .andExpect(jsonPath("$.workOrder.requirements[0].consumedQty").value(18));
        exec(wo, "scraps", useBody(ln(2, "1", null, l2, "DAMAGED"))).andExpect(status().isOk()).andExpect(jsonPath("$.workOrder.requirements[1].scrappedQty").value(1));
        exec(wo, "returns", whBody(whA, ln(1, "2", binA, null, null))).andExpect(status().isOk()).andExpect(jsonPath("$.workOrder.requirements[0].returnedQty").value(2));
        assertThat(onHand(rm1, "RAW")).isEqualByComparingTo("32");
        assertThat(ledgerCount(wo, "CONSUME") + ledgerCount(wo, "SCRAP")).as("consume and scrap are work-order records, not ledger rows").isZero();

        exec(wo, "outputs", "{\"qty\":10,\"binId\":\"" + binA + "\"}").andExpect(status().isOk()).andExpect(jsonPath("$.workOrder.completedBaseQty").value(10));
        assertThat(onHand(fg, "FG")).isEqualByComparingTo("10");

        mvc.perform(post("/api/v1/work-orders/" + wo + "/complete").header("Authorization", mgrA.bearer())).andExpect(status().isOk())
           .andExpect(jsonPath("$.status").value("COMPLETED")).andExpect(jsonPath("$.actualEnd").exists()).andExpect(jsonPath("$.actualStart").exists());
        mvc.perform(get("/api/v1/work-orders/" + wo + "/movements").header("Authorization", viewerA.bearer())).andExpect(status().isOk()).andExpect(jsonPath("$", hasSize(9)));
        mvc.perform(get("/api/v1/work-orders/" + wo + "/genealogy").header("Authorization", viewerA.bearer())).andExpect(status().isOk())
           .andExpect(jsonPath("$.inputs", hasSize(3))).andExpect(jsonPath("$.outputs", hasSize(1)));
        // the ledger reconciles with balances
        mvc.perform(get("/api/v1/stock/reconcile?factoryId=" + fa).header("Authorization", mgrA.bearer())).andExpect(status().isOk()).andExpect(jsonPath("$", empty()));
        // issue and return tie out between the work order and the ledger
        BigDecimal ledgerNet = jdbc.queryForObject("select coalesce(-sum(qty_delta_base), 0) from inv.stock_ledger where correlation_id = ? and item_id = ?", BigDecimal.class, wo, rm1);
        assertThat(ledgerNet).isEqualByComparingTo("18");
    }

    @Test void lotTraceGoesForwardAndBackward() throws Exception {
        stock(rm1, "50", null);
        UUID l1 = stock(rmLot, "20", "RM-T1");
        UUID wo = releasedWo(fg, "5", true); // rm1 x10, rmLot x5
        exec(wo, "issues", whBody(whA, ln(1, "10", binA, null, null), ln(2, "5", binA, l1, null))).andExpect(status().isOk());
        exec(wo, "consumptions", useBody(ln(1, "10", null, null, null), ln(2, "5", null, l1, null))).andExpect(status().isOk());
        String out = exec(wo, "outputs", "{\"qty\":5}").andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        assertThat(out).contains("\"kind\":\"OUTPUT\"");
        mvc.perform(get("/api/v1/work-orders/trace?lotId=" + l1).header("Authorization", viewerA.bearer())).andExpect(status().isOk())
           .andExpect(jsonPath("$", hasSize(1))).andExpect(jsonPath("$[0].role").value("INPUT")).andExpect(jsonPath("$[0].qty").value(5))
           .andExpect(jsonPath("$[0].outputs", hasSize(1)));
        mvc.perform(get("/api/v1/work-orders/trace?lotId=" + l1).header("Authorization", mgrB.bearer())).andExpect(status().isOk()).andExpect(jsonPath("$", empty()));
    }

    @Test void outputIntoANewLotAndBackwardTrace() throws Exception {
        approvedBom(fgLot, new Object[]{rm1, "1"});
        stock(rm1, "10", null);
        String json = mvc.perform(post("/api/v1/work-orders").header("Authorization", mgrA.bearer()).contentType(MediaType.APPLICATION_JSON)
                .content("{\"factoryId\":\"" + fa + "\",\"itemId\":\"" + fgLot + "\",\"plannedQty\":4,\"uom\":\"PCS\",\"outputWarehouseId\":\"" + whA + "\"}"))
                .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString();
        UUID wo = UUID.fromString(json.replaceAll(".*?\"id\":\"([0-9a-f-]{36})\".*", "$1"));
        mvc.perform(post("/api/v1/work-orders/" + wo + "/release").header("Authorization", mgrA.bearer())).andExpect(status().isOk());
        exec(wo, "issues", whBody(whA, ln(1, "4", binA, null, null))).andExpect(status().isOk());
        exec(wo, "outputs", "{\"qty\":4}").andExpect(status().isUnprocessableEntity()); // lot-tracked finished good needs a lot number
        UUID fgLotId = UUID.fromString(exec(wo, "outputs", "{\"qty\":4,\"lotNo\":\"FG-LOT-1\"}").andExpect(status().isOk()).andExpect(jsonPath("$.movements[0].lotNo").value("FG-LOT-1"))
                .andReturn().getResponse().getContentAsString().replaceAll(".*?\"movements\":\\[\\{\"id\":\"[0-9a-f-]{36}\",\"kind\":\"OUTPUT\".*?\"lotId\":\"([0-9a-f-]{36})\".*", "$1"));
        mvc.perform(get("/api/v1/work-orders/trace?lotId=" + fgLotId).header("Authorization", viewerA.bearer())).andExpect(status().isOk())
           .andExpect(jsonPath("$[0].role").value("OUTPUT")).andExpect(jsonPath("$[0].inputs", hasSize(1)));
    }

    // ---------------------------------------------------------------- limits and atomicity
    @Test void issueLimitsAreEnforcedAndAFailingLineRollsEverythingBack() throws Exception {
        stock(rm1, "50", null);
        UUID l1 = stock(rmLot, "20", "RM-A1");
        UUID wo = releasedWo(fg, "10", true);  // rm1 x20, rmLot x10
        exec(wo, "issues", whBody(whA, ln(1, "15", binA, null, null), ln(1, "6", binA, null, null))).andExpect(status().isUnprocessableEntity())
           .andExpect(jsonPath("$.message", containsString("exceed the requirement")));
        exec(wo, "issues", whBody(whA, ln(1, "5", binA, null, null), ln(2, "100", binA, l1, null))).andExpect(status().isUnprocessableEntity());
        exec(wo, "issues", whBody(whA, ln(9, "1", binA, null, null))).andExpect(status().isUnprocessableEntity()).andExpect(jsonPath("$.message", containsString("no material requirement")));
        exec(wo, "issues", whBody(whA, ln(2, "1", binA, null, null))).andExpect(status().isUnprocessableEntity()); // lot-tracked component without a lot
        exec(wo, "issues", whBody(whB, ln(1, "1", binA, null, null))).andExpect(status().isUnprocessableEntity()); // warehouse of another factory
        assertThat(onHand(rm1, "RAW")).isEqualByComparingTo("50");
        assertThat(ledgerCount(wo, "ISSUE_TO_WO")).isZero();
        assertThat(jdbc.queryForObject("select issued_qty from wo.wo_material_requirement where wo_id = ? and line_no = 1", BigDecimal.class, wo)).isEqualByComparingTo("0");
        assertThat(statusOf(wo)).isEqualTo("RELEASED");
    }

    @Test void consumeScrapAndReturnAreLimitedToTheWipOfThatLot() throws Exception {
        stock(rm1, "50", null);
        UUID l1 = stock(rmLot, "20", "RM-B1"), l2 = stock(rmLot, "20", "RM-B2");
        UUID wo = releasedWo(fg, "10", true);
        exec(wo, "issues", whBody(whA, ln(1, "10", binA, null, null), ln(2, "5", binA, l1, null))).andExpect(status().isOk());
        exec(wo, "consumptions", useBody(ln(1, "11", null, null, null))).andExpect(status().isUnprocessableEntity()).andExpect(jsonPath("$.message", containsString("only 10")));
        exec(wo, "consumptions", useBody(ln(2, "1", null, l2, null))).andExpect(status().isUnprocessableEntity());  // lot never issued
        exec(wo, "scraps", useBody(ln(1, "1", null, null, null))).andExpect(status().isUnprocessableEntity()).andExpect(jsonPath("$.message", containsString("reason")));
        exec(wo, "returns", whBody(whA, ln(2, "6", binA, l1, null))).andExpect(status().isUnprocessableEntity());
        exec(wo, "consumptions", useBody(ln(2, "5", null, l1, null))).andExpect(status().isOk());
        exec(wo, "returns", whBody(whA, ln(2, "1", binA, l1, null))).andExpect(status().isUnprocessableEntity()); // already consumed
        assertThatThrownBy(() -> jdbc.update("update wo.wo_material_requirement set consumed_qty = issued_qty + 1 where wo_id = ?", wo)).as("check constraint").isInstanceOf(Exception.class);
    }

    @Test void outputRulesAndCompletionRules() throws Exception {
        stock(rm1, "50", null);
        UUID l1 = stock(rmLot, "20", "RM-C1");
        UUID wo = releasedWo(fg, "10", false);
        mvc.perform(post("/api/v1/work-orders/" + wo + "/complete").header("Authorization", mgrA.bearer())).andExpect(status().isConflict()); // not started
        exec(wo, "issues", whBody(whA, ln(1, "20", binA, null, null), ln(2, "10", binA, l1, null))).andExpect(status().isOk());
        exec(wo, "outputs", "{\"qty\":5}").andExpect(status().isUnprocessableEntity()).andExpect(jsonPath("$.message", containsString("warehouse")));
        exec(wo, "outputs", "{\"warehouseId\":\"" + whA + "\",\"qty\":12}").andExpect(status().isUnprocessableEntity()).andExpect(jsonPath("$.message", containsString("110%")));
        mvc.perform(post("/api/v1/work-orders/" + wo + "/complete").header("Authorization", mgrA.bearer())).andExpect(status().isUnprocessableEntity())
           .andExpect(jsonPath("$.message", containsString("at least one output")));
        exec(wo, "outputs", "{\"warehouseId\":\"" + whA + "\",\"qty\":11}").andExpect(status().isOk()); // within 110 %
        mvc.perform(post("/api/v1/work-orders/" + wo + "/complete").header("Authorization", mgrA.bearer())).andExpect(status().isUnprocessableEntity())
           .andExpect(jsonPath("$.message", containsString("still in progress")));
        exec(wo, "consumptions", useBody(ln(1, "20", null, null, null), ln(2, "10", null, l1, null))).andExpect(status().isOk());
        mvc.perform(post("/api/v1/work-orders/" + wo + "/complete").header("Authorization", mgrA.bearer())).andExpect(status().isOk());
        exec(wo, "outputs", "{\"warehouseId\":\"" + whA + "\",\"qty\":1}").andExpect(status().isConflict());
        mvc.perform(post("/api/v1/work-orders/" + wo + "/complete").header("Authorization", mgrA.bearer())).andExpect(status().isConflict());
    }

    @Test void executionNeedsAReleasedOrderAndHoldBlocksIt() throws Exception {
        stock(rm1, "50", null);
        String json = mvc.perform(post("/api/v1/work-orders").header("Authorization", mgrA.bearer()).contentType(MediaType.APPLICATION_JSON)
                .content("{\"factoryId\":\"" + fa + "\",\"itemId\":\"" + fg + "\",\"plannedQty\":5,\"uom\":\"PCS\"}")).andExpect(status().isCreated()).andReturn().getResponse().getContentAsString();
        UUID draft = UUID.fromString(json.replaceAll(".*?\"id\":\"([0-9a-f-]{36})\".*", "$1"));
        exec(draft, "issues", whBody(whA, ln(1, "1", binA, null, null))).andExpect(status().isConflict());
        UUID wo = releasedWo(fgLot, "5", true);
        exec(wo, "issues", whBody(whA, ln(1, "2", binA, null, null))).andExpect(status().isOk());
        mvc.perform(post("/api/v1/work-orders/" + wo + "/hold").header("Authorization", mgrA.bearer()).contentType(MediaType.APPLICATION_JSON).content("{\"reason\":\"x\"}")).andExpect(status().isOk());
        exec(wo, "issues", whBody(whA, ln(1, "1", binA, null, null))).andExpect(status().isConflict());
        mvc.perform(post("/api/v1/work-orders/" + wo + "/cancel").header("Authorization", mgrA.bearer()).contentType(MediaType.APPLICATION_JSON).content("{\"reason\":\"x\"}"))
           .andExpect(status().isConflict()).andExpect(jsonPath("$.message", containsString("still issued")));
        mvc.perform(post("/api/v1/work-orders/" + wo + "/resume").header("Authorization", mgrA.bearer())).andExpect(status().isOk()).andExpect(jsonPath("$.status").value("IN_PROGRESS"));
        exec(wo, "returns", whBody(whA, ln(1, "2", binA, null, null))).andExpect(status().isOk());
    }

    // ---------------------------------------------------------------- idempotency, permissions, concurrency
    @Test void aRepeatedKeyReturnsTheOriginalAndNeverPostsTwice() throws Exception {
        stock(rm1, "50", null);
        UUID wo = releasedWo(fg, "10", true);
        UUID key = UUID.randomUUID();
        String body = whBody(whA, ln(1, "5", binA, null, null));
        exec(mgrA, wo, "issues", key, body).andExpect(status().isOk()).andExpect(jsonPath("$.duplicate").value(false));
        exec(mgrA, wo, "issues", key, body).andExpect(status().isOk()).andExpect(jsonPath("$.duplicate").value(true)).andExpect(jsonPath("$.movements", hasSize(1)));
        assertThat(onHand(rm1, "RAW")).isEqualByComparingTo("45");
        assertThat(ledgerCount(wo, "ISSUE_TO_WO")).isEqualTo(1);
        exec(mgrA, wo, "issues", key, whBody(whA, ln(1, "6", binA, null, null))).andExpect(status().isConflict());
        exec(mgrA, wo, "returns", key, whBody(whA, ln(1, "1", binA, null, null))).andExpect(status().isConflict());
        mvc.perform(post("/api/v1/work-orders/" + wo + "/issues").header("Authorization", mgrA.bearer()).contentType(MediaType.APPLICATION_JSON).content(body)).andExpect(status().isBadRequest());
    }

    @Test void concurrentSameKeyPostsOnce() throws Exception {
        stock(rm1, "50", null);
        UUID wo = releasedWo(fg, "10", true);
        UUID key = UUID.randomUUID();
        String body = whBody(whA, ln(1, "5", binA, null, null));
        var pool = Executors.newFixedThreadPool(2);
        try {
            Callable<Integer> a = () -> exec(mgrA, wo, "issues", key, body).andReturn().getResponse().getStatus();
            List<Integer> codes = pool.invokeAll(List.of(a, a)).stream().map(f -> { try { return f.get(); } catch (Exception e) { throw new RuntimeException(e); } }).toList();
            assertThat(codes).containsExactly(200, 200);
        } finally {
            pool.shutdownNow();
        }
        assertThat(ledgerCount(wo, "ISSUE_TO_WO")).isEqualTo(1);
        assertThat(onHand(rm1, "RAW")).isEqualByComparingTo("45");
    }

    @Test void concurrentIssuesCannotExceedTheRequirement() throws Exception {
        stock(rm1, "100", null);
        UUID wo = releasedWo(fg, "10", true); // rm1 requirement 20
        var pool = Executors.newFixedThreadPool(2);
        try {
            Callable<Integer> a = () -> exec(mgrA, wo, "issues", UUID.randomUUID(), whBody(whA, ln(1, "15", binA, null, null))).andReturn().getResponse().getStatus();
            List<Integer> codes = pool.invokeAll(List.of(a, a)).stream().map(f -> { try { return f.get(); } catch (Exception e) { throw new RuntimeException(e); } }).toList();
            assertThat(codes).containsExactlyInAnyOrder(200, 422);
        } finally {
            pool.shutdownNow();
        }
        assertThat(onHand(rm1, "RAW")).isEqualByComparingTo("85");
    }

    @Test void permissionsAndScope() throws Exception {
        stock(rm1, "50", null);
        UUID wo = releasedWo(fg, "10", true);
        String body = whBody(whA, ln(1, "1", binA, null, null));
        exec(viewerA, wo, "issues", UUID.randomUUID(), body).andExpect(status().isForbidden());
        exec(mgrB, wo, "issues", UUID.randomUUID(), body).andExpect(status().isNotFound());
        mvc.perform(get("/api/v1/work-orders/" + wo + "/movements").header("Authorization", mgrB.bearer())).andExpect(status().isNotFound());
        mvc.perform(get("/api/v1/work-orders/" + wo + "/genealogy").header("Authorization", mgrB.bearer())).andExpect(status().isNotFound());
        mvc.perform(post("/api/v1/work-orders/" + wo + "/complete").header("Authorization", viewerA.bearer())).andExpect(status().isForbidden());
        assertThat(ledgerCount(wo, "ISSUE_TO_WO")).isZero();
    }

    @Test void movementsAreAppendOnly() throws Exception {
        stock(rm1, "50", null);
        UUID wo = releasedWo(fg, "10", true);
        exec(wo, "issues", whBody(whA, ln(1, "5", binA, null, null))).andExpect(status().isOk());
        assertThatThrownBy(() -> jdbc.update("update wo.wo_movement set qty = 1 where wo_id = ?", wo)).hasMessageContaining("append-only");
        assertThatThrownBy(() -> jdbc.update("delete from wo.wo_movement where wo_id = ?", wo)).hasMessageContaining("append-only");
    }
}

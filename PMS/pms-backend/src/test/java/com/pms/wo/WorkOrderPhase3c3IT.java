package com.pms.wo;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.empty;
import static org.hamcrest.Matchers.hasItem;
import static org.hamcrest.Matchers.hasSize;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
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
import java.time.Instant;
import java.time.temporal.ChronoUnit;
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
class WorkOrderPhase3c3IT extends PostgresIT {

    @Autowired MockMvc mvc;
    @Autowired JdbcTemplate jdbc;
    @Autowired InventoryPostingService posting;
    @Autowired TransactionTemplate tx;

    UUID fa, fb, whA, whB, binA, fg, fgSerialAuto, fgSerialManual, fgSerialPack, rm1, rmLot;
    User admin, mgrA, mgrB, viewerA;

    @BeforeEach
    void fixture() {
        String tag = UUID.randomUUID().toString().substring(0, 8).toUpperCase();
        UUID org = UUID.randomUUID(), le = UUID.randomUUID();
        jdbc.update("insert into org.organization(id, code, name) values (?, ?, 'O')", org, "O33" + tag);
        jdbc.update("insert into org.legal_entity(id, organization_id, code, name) values (?, ?, ?, 'LE')", le, org, "L33" + tag);
        fa = factory(org, le, "FA" + tag);
        fb = factory(org, le, "FB" + tag);
        whA = warehouse(fa, "WA");
        whB = warehouse(fb, "WB");
        binA = UUID.randomUUID();
        jdbc.update("insert into org.bin(id, warehouse_id, code) values (?, ?, 'BIN1')", binA, whA);

        fg = item("FG-" + tag, "FINISHED_GOOD", false, false, null);
        fgSerialAuto = item("FGA-" + tag, "FINISHED_GOOD", true, true, "{\"assignAt\":\"OUTPUT\",\"mode\":\"AUTO\",\"prefix\":\"TATA-FG\",\"padLength\":6}");
        fgSerialManual = item("FGM-" + tag, "FINISHED_GOOD", true, true, "{\"assignAt\":\"OUTPUT\",\"mode\":\"MANUAL\"}");
        fgSerialPack = item("FGP-" + tag, "FINISHED_GOOD", true, true, "{\"assignAt\":\"PACK\",\"mode\":\"MANUAL\"}");
        rm1 = item("RM1-" + tag, "RAW_MATERIAL", false, false, null);
        rmLot = item("RML-" + tag, "RAW_MATERIAL", true, false, null);

        admin = TestUsers.create(jdbc, "SUPER_ADMIN", "ORG", null);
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

    private UUID item(String code, String kind, boolean lotTracked, boolean serialTracked, String serialPolicy) {
        UUID id = UUID.randomUUID();
        jdbc.update("insert into item.item(id, code, name, kind, base_uom, is_lot_tracked, is_serial_tracked, serial_policy) values (?, ?, ?, ?, 'PCS', ?, ?, ?::jsonb)",
                id, code, code, kind, lotTracked, serialTracked, serialPolicy);
        jdbc.update("insert into item.item_factory(id, item_id, factory_id, active) values (?, ?, ?, true)", UUID.randomUUID(), id, fa);
        return id;
    }

    private UUID stock(UUID item, String qty, String lotNo, Instant expiresAt) {
        return tx.execute(s -> posting.post(new PostingCommand(fa, whA, binA, item, InventoryClass.RAW, MovementKind.RECEIPT,
                new BigDecimal(qty), "PCS", lotNo == null ? null : new LotSpec(lotNo, null, null, expiresAt),
                null, "TEST_RECEIPT", UUID.randomUUID(), "1", UUID.randomUUID(), null)).lotId());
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

    private UUID createWo(UUID product, String qty) throws Exception {
        String json = mvc.perform(post("/api/v1/work-orders").header("Authorization", mgrA.bearer()).contentType(MediaType.APPLICATION_JSON)
                .content("{\"factoryId\":\"" + fa + "\",\"itemId\":\"" + product + "\",\"plannedQty\":" + qty + ",\"uom\":\"PCS\",\"outputWarehouseId\":\"" + whA + "\"}"))
                .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString();
        return UUID.fromString(json.replaceAll(".*?\"id\":\"([0-9a-f-]{36})\".*", "$1"));
    }

    private UUID releaseWo(UUID wo, boolean reserve) throws Exception {
        mvc.perform(post("/api/v1/work-orders/" + wo + "/release").param("reserve", String.valueOf(reserve))
                .header("Authorization", mgrA.bearer())).andExpect(status().isOk());
        return wo;
    }

    private ResultActions exec(User u, UUID wo, String path, UUID key, String body) throws Exception {
        return mvc.perform(post("/api/v1/work-orders/" + wo + "/" + path).header("Authorization", u.bearer())
                .header("Idempotency-Key", key.toString()).contentType(MediaType.APPLICATION_JSON).content(body));
    }

    private User userWithPermissions(UUID factoryId, String... perms) {
        UUID staffId = UUID.randomUUID();
        UUID grantId = UUID.randomUUID();
        UUID roleId = UUID.randomUUID();
        String sub = "custom-" + staffId;
        String roleCode = "R_" + roleId.toString().substring(0, 8).toUpperCase();
        jdbc.update("insert into iam.staff_profile(id, identity_issuer, auth_subject, full_name, email, status) values (?, ?, ?, 'Custom', ?, 'ACTIVE')",
                staffId, com.pms.support.TestJwts.ISSUER, sub, sub + "@test.local");
        jdbc.update("insert into iam.role(id, code, name, system_role) values (?, ?, ?, false)", roleId, roleCode, roleCode);
        for (String p : perms) {
            jdbc.update("insert into iam.role_permission(role_id, permission_code) values (?, ?)", roleId, p);
        }
        jdbc.update("insert into iam.staff_scope_grant(id, staff_profile_id, role_id, scope_type, scope_id, reason) values (?, ?, ?, 'FACTORY', ?, 'test')",
                grantId, staffId, roleId, factoryId);
        return new User(staffId, grantId, sub);
    }

    // ---------------------------------------------------------------- 1. Reservations lifecycle
    @Test
    void releaseReservesFefoSkippingExpiredAndQuarantinedAndExcludesAvailableStock() throws Exception {
        stock(rm1, "10", null, null);
        UUID lotLate = stock(rmLot, "5", "LOT-LATE", Instant.now().plus(60, ChronoUnit.DAYS));
        UUID lotEarly = stock(rmLot, "6", "LOT-EARLY", Instant.now().plus(10, ChronoUnit.DAYS));
        UUID lotExp = stock(rmLot, "10", "LOT-EXP", Instant.now().minus(1, ChronoUnit.DAYS));
        UUID lotQuar = stock(rmLot, "10", "LOT-QUAR", Instant.now().plus(5, ChronoUnit.DAYS));
        jdbc.update("update inv.lot set status = 'QUARANTINE' where id = ?", lotQuar);

        approvedBom(fg, new Object[]{rm1, "1"}, new Object[]{rmLot, "1"});
        UUID wo1 = createWo(fg, "8");
        releaseWo(wo1, true);

        // FEFO: lotEarly (6) reserved before lotLate (2); expired and quarantined skipped
        mvc.perform(get("/api/v1/work-orders/" + wo1 + "/reservations").header("Authorization", viewerA.bearer()))
                .andExpect(status().isOk())
                .andExpect(header().string("X-Total-Count", "3"))
                .andExpect(jsonPath("$", hasSize(3)));

        BigDecimal resEarly = jdbc.queryForObject("select qty_reserved from inv.stock_balance where lot_id = ?", BigDecimal.class, lotEarly);
        BigDecimal resLate = jdbc.queryForObject("select qty_reserved from inv.stock_balance where lot_id = ?", BigDecimal.class, lotLate);
        BigDecimal resExp = jdbc.queryForObject("select qty_reserved from inv.stock_balance where lot_id = ?", BigDecimal.class, lotExp);
        BigDecimal resQuar = jdbc.queryForObject("select qty_reserved from inv.stock_balance where lot_id = ?", BigDecimal.class, lotQuar);
        assertThat(resEarly).isEqualByComparingTo("6");
        assertThat(resLate).isEqualByComparingTo("2");
        assertThat(resExp).isEqualByComparingTo("0");
        assertThat(resQuar).isEqualByComparingTo("0");

        // /stock shows qtyOnHand, qtyReserved, qtyAvailable
        mvc.perform(get("/api/v1/stock").param("itemId", rm1.toString()).header("Authorization", viewerA.bearer()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].qtyOnHand").value(10))
                .andExpect(jsonPath("$[0].qtyReserved").value(8))
                .andExpect(jsonPath("$[0].qtyAvailable").value(2));

        // WO2 cannot issue rm1 beyond the remaining 2 available
        UUID wo2 = createWo(fg, "5");
        releaseWo(wo2, false);
        exec(mgrA, wo2, "issues", UUID.randomUUID(),
                "{\"warehouseId\":\"" + whA + "\",\"lines\":[{\"lineNo\":1,\"qty\":5,\"binId\":\"" + binA + "\"}]}")
                .andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.code").value("INSUFFICIENT_STOCK"));

        // WO1 issues its own reserved 8 of rm1 + 6 of lotEarly + 2 of lotLate -> reservations consumed
        exec(mgrA, wo1, "issues", UUID.randomUUID(),
                "{\"warehouseId\":\"" + whA + "\",\"lines\":[{\"lineNo\":1,\"qty\":8,\"binId\":\"" + binA + "\"},"
                        + "{\"lineNo\":2,\"qty\":6,\"binId\":\"" + binA + "\",\"lotId\":\"" + lotEarly + "\"},"
                        + "{\"lineNo\":2,\"qty\":2,\"binId\":\"" + binA + "\",\"lotId\":\"" + lotLate + "\"}]}")
                .andExpect(status().isOk());

        assertThat(jdbc.queryForObject("select qty_reserved from inv.stock_balance where item_id = ?", BigDecimal.class, rm1))
                .isEqualByComparingTo("0");
        assertThat(jdbc.queryForObject("select count(*) from inv.reservation where source_doc_id = ? and status = 'CONSUMED'",
                Integer.class, wo1)).isEqualTo(3);
    }

    @Test
    void alternateLotIssueTrimsExcessReservationAndCancelAndCompleteReleaseReservations() throws Exception {
        UUID l1 = stock(rmLot, "5", "L1", Instant.now().plus(5, ChronoUnit.DAYS));
        UUID l2 = stock(rmLot, "10", "L2", Instant.now().plus(20, ChronoUnit.DAYS));
        approvedBom(fg, new Object[]{rmLot, "1"});

        // Reserve 5 of L1 (FEFO) for WO1, then issue 2 from L1 and 3 from L2 -> remaining 3 on L1 must be trimmed
        UUID wo1 = releaseWo(createWo(fg, "5"), true);
        assertThat(jdbc.queryForObject("select qty_reserved from inv.stock_balance where lot_id = ?", BigDecimal.class, l1))
                .isEqualByComparingTo("5");
        exec(mgrA, wo1, "issues", UUID.randomUUID(),
                "{\"warehouseId\":\"" + whA + "\",\"lines\":[{\"lineNo\":1,\"qty\":2,\"binId\":\"" + binA + "\",\"lotId\":\"" + l1 + "\"},"
                        + "{\"lineNo\":1,\"qty\":3,\"binId\":\"" + binA + "\",\"lotId\":\"" + l2 + "\"}]}")
                .andExpect(status().isOk());
        assertThat(jdbc.queryForObject("select qty_reserved from inv.stock_balance where lot_id = ?", BigDecimal.class, l1))
                .isEqualByComparingTo("0");

        // Cancel releases reservations
        UUID woCancel = releaseWo(createWo(fg, "3"), true);
        assertThat(jdbc.queryForObject("select qty_reserved from inv.stock_balance where lot_id = ?", BigDecimal.class, l1))
                .isEqualByComparingTo("3");
        mvc.perform(post("/api/v1/work-orders/" + woCancel + "/cancel").header("Authorization", mgrA.bearer())
                .contentType(MediaType.APPLICATION_JSON).content("{\"reason\":\"no longer needed\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.requirements[0].reservedQty").value(0));
        assertThat(jdbc.queryForObject("select qty_reserved from inv.stock_balance where lot_id = ?", BigDecimal.class, l1))
                .isEqualByComparingTo("0");

        // Complete releases any unissued remaining reservations (e.g., short-issued optional/under-issued requirement)
        UUID woComp = releaseWo(createWo(fg, "3"), false);
        mvc.perform(post("/api/v1/work-orders/" + woComp + "/reservations").header("Authorization", mgrA.bearer())
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"warehouseId\":\"" + whA + "\",\"lines\":[{\"lineNo\":1,\"qty\":2,\"binId\":\"" + binA + "\",\"lotId\":\"" + l2 + "\"}]}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.workOrder.requirements[0].reservedQty").value(2));
        exec(mgrA, woComp, "issues", UUID.randomUUID(),
                "{\"warehouseId\":\"" + whA + "\",\"lines\":[{\"lineNo\":1,\"qty\":1,\"binId\":\"" + binA + "\",\"lotId\":\"" + l2 + "\"}]}")
                .andExpect(status().isOk());
        exec(mgrA, woComp, "consumptions", UUID.randomUUID(),
                "{\"lines\":[{\"lineNo\":1,\"qty\":1,\"lotId\":\"" + l2 + "\"}]}")
                .andExpect(status().isOk());
        exec(mgrA, woComp, "outputs", UUID.randomUUID(), "{\"qty\":1}").andExpect(status().isOk());
        mvc.perform(post("/api/v1/work-orders/" + woComp + "/complete").header("Authorization", mgrA.bearer()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.requirements[0].reservedQty").value(0));
        assertThat(jdbc.queryForObject("select qty_reserved from inv.stock_balance where lot_id = ?", BigDecimal.class, l2))
                .isEqualByComparingTo("0");

        // Manual release endpoint
        UUID woMan = releaseWo(createWo(fg, "2"), true);
        assertThat(jdbc.queryForObject("select qty_reserved from inv.stock_balance where lot_id = ?", BigDecimal.class, l1))
                .isEqualByComparingTo("2");
        mvc.perform(post("/api/v1/work-orders/" + woMan + "/reservations/release").header("Authorization", mgrA.bearer())
                .contentType(MediaType.APPLICATION_JSON).content("{\"reason\":\"reallocate\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.requirements[0].reservedQty").value(0));
        assertThat(jdbc.queryForObject("select qty_reserved from inv.stock_balance where lot_id = ?", BigDecimal.class, l1))
                .isEqualByComparingTo("0");
    }

    @Test
    void concurrentReleasesNeverOversubscribeAvailableStock() throws Exception {
        stock(rm1, "10", null, null);
        approvedBom(fg, new Object[]{rm1, "1"});
        UUID w1 = createWo(fg, "8");
        UUID w2 = createWo(fg, "8");
        var pool = Executors.newFixedThreadPool(2);
        try {
            Callable<Integer> c1 = () -> mvc.perform(post("/api/v1/work-orders/" + w1 + "/release").header("Authorization", mgrA.bearer())).andReturn().getResponse().getStatus();
            Callable<Integer> c2 = () -> mvc.perform(post("/api/v1/work-orders/" + w2 + "/release").header("Authorization", mgrA.bearer())).andReturn().getResponse().getStatus();
            List<Integer> codes = pool.invokeAll(List.of(c1, c2)).stream().map(f -> { try { return f.get(); } catch (Exception e) { throw new RuntimeException(e); } }).toList();
            assertThat(codes).containsExactly(200, 200);
        } finally {
            pool.shutdownNow();
        }
        BigDecimal totalRes = jdbc.queryForObject("select qty_reserved from inv.stock_balance where item_id = ?", BigDecimal.class, rm1);
        assertThat(totalRes).isEqualByComparingTo("10");
    }

    // ---------------------------------------------------------------- 2. Expiry & quarantine guard on WO issue
    @Test
    void workOrderCannotIssueExpiredOrQuarantinedLotWithoutOverride() throws Exception {
        UUID expLot = stock(rmLot, "5", "EXP-WO", Instant.now().minus(1, ChronoUnit.DAYS));
        UUID quarLot = stock(rmLot, "5", "QUAR-WO", Instant.now().plus(10, ChronoUnit.DAYS));
        jdbc.update("update inv.lot set status = 'QUARANTINE' where id = ?", quarLot);
        approvedBom(fg, new Object[]{rmLot, "1"});
        UUID wo = releaseWo(createWo(fg, "4"), false);

        exec(mgrA, wo, "issues", UUID.randomUUID(),
                "{\"warehouseId\":\"" + whA + "\",\"lines\":[{\"lineNo\":1,\"qty\":1,\"binId\":\"" + binA + "\",\"lotId\":\"" + expLot + "\"}]}")
                .andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.code").value("LOT_EXPIRED"));

        exec(mgrA, wo, "issues", UUID.randomUUID(),
                "{\"warehouseId\":\"" + whA + "\",\"lines\":[{\"lineNo\":1,\"qty\":1,\"binId\":\"" + binA + "\",\"lotId\":\"" + quarLot + "\"}]}")
                .andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.code").value("LOT_QUARANTINED"));

        User overA = userWithPermissions(fa, "WO_VIEW", "WO_EXECUTE", "INV_EXPIRED_OVERRIDE");
        User overB = userWithPermissions(fb, "WO_VIEW", "WO_EXECUTE", "INV_EXPIRED_OVERRIDE");
        String ovrBody = "{\"warehouseId\":\"" + whA + "\",\"lines\":[{\"lineNo\":1,\"qty\":1,\"binId\":\"" + binA + "\",\"lotId\":\"" + expLot + "\",\"expiredOverrideReason\":\"QA pass\"}]}";
        exec(mgrA, wo, "issues", UUID.randomUUID(), ovrBody).andExpect(status().isForbidden());
        exec(overB, wo, "issues", UUID.randomUUID(), ovrBody).andExpect(status().isNotFound());
        exec(overA, wo, "issues", UUID.randomUUID(), ovrBody).andExpect(status().isOk());
        assertThat(jdbc.queryForObject("select count(*) from audit.audit_log where action = 'LOT_EXPIRED_OVERRIDE' and entity_id = ?", Integer.class, expLot)).isEqualTo(1);
    }

    // ---------------------------------------------------------------- 3. Serial policy + production lot + trace (lots, serials, pallets)
    @Test
    void serialPolicyAutoAndManualAndPackPlusFullTraceWithPallets() throws Exception {
        UUID rmL = stock(rmLot, "10", "RM-TRACE-1", Instant.now().plus(30, ChronoUnit.DAYS));
        approvedBom(fgSerialAuto, new Object[]{rmLot, "1"});
        UUID wo = releaseWo(createWo(fgSerialAuto, "5"), true);

        exec(mgrA, wo, "issues", UUID.randomUUID(),
                "{\"warehouseId\":\"" + whA + "\",\"lines\":[{\"lineNo\":1,\"qty\":5,\"binId\":\"" + binA + "\",\"lotId\":\"" + rmL + "\"}]}")
                .andExpect(status().isOk());
        exec(mgrA, wo, "consumptions", UUID.randomUUID(),
                "{\"lines\":[{\"lineNo\":1,\"qty\":5,\"lotId\":\"" + rmL + "\"}]}")
                .andExpect(status().isOk());

        // Auto serial assignment at output
        String outJson = exec(mgrA, wo, "outputs", UUID.randomUUID(), "{\"qty\":3,\"binId\":\"" + binA + "\",\"lotNo\":\"FG-AUTO-1\"}")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.movements[0].serials", hasSize(3)))
                .andExpect(jsonPath("$.movements[0].serials[0]").value("TATA-FG-000001"))
                .andExpect(jsonPath("$.movements[0].serials[2]").value("TATA-FG-000003"))
                .andReturn().getResponse().getContentAsString();
        UUID fgLotId = UUID.fromString(outJson.replaceAll(".*?\"movements\":\\[\\{\"id\":\"[0-9a-f-]{36}\",\"kind\":\"OUTPUT\".*?\"lotId\":\"([0-9a-f-]{36})\".*", "$1"));
        assertThat(jdbc.queryForObject("select origin from inv.lot where id = ?", String.class, fgLotId)).isEqualTo("PRODUCTION");
        assertThat(jdbc.queryForObject("select count(*) from inv.serial_unit where lot_id = ? and status = 'IN_STOCK'", Integer.class, fgLotId)).isEqualTo(3);

        // Second output continues sequence without collision
        exec(mgrA, wo, "outputs", UUID.randomUUID(), "{\"qty\":2,\"binId\":\"" + binA + "\",\"lotNo\":\"FG-AUTO-1\"}")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.movements[0].serials[0]").value("TATA-FG-000004"))
                .andExpect(jsonPath("$.movements[0].serials[1]").value("TATA-FG-000005"));

        // Pack FG lot + serials onto a pallet
        String palletJson = mvc.perform(post("/api/v1/pallets").header("Authorization", mgrA.bearer())
                .contentType(MediaType.APPLICATION_JSON).content("{\"warehouseId\":\"" + whA + "\",\"binId\":\"" + binA + "\"}"))
                .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString();
        UUID palletId = UUID.fromString(palletJson.replaceAll(".*?\"id\":\"([0-9a-f-]{36})\".*", "$1"));
        String palletCode = palletJson.replaceAll(".*?\"code\":\"([^\"]+)\".*", "$1");
        mvc.perform(put("/api/v1/pallets/" + palletId + "/contents").header("Authorization", mgrA.bearer())
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"lines\":[{\"itemId\":\"" + fgSerialAuto + "\",\"lotId\":\"" + fgLotId + "\",\"inventoryClass\":\"FG\",\"qty\":3,\"serials\":[\"TATA-FG-000001\",\"TATA-FG-000002\",\"TATA-FG-000003\"]}]}"))
                .andExpect(status().isOk());

        // Genealogy includes serials & pallet SSCC
        mvc.perform(get("/api/v1/work-orders/" + wo + "/genealogy").header("Authorization", viewerA.bearer()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.outputs[0].serials", hasSize(5)))
                .andExpect(jsonPath("$.outputs[0].pallets[0].code").value(palletCode));

        // Forward trace by RM lotNo
        mvc.perform(get("/api/v1/work-orders/trace").param("lotNo", "RM-TRACE-1").header("Authorization", viewerA.bearer()))
                .andExpect(status().isOk())
                .andExpect(header().string("X-Total-Count", "1"))
                .andExpect(jsonPath("$[0].role").value("INPUT"))
                .andExpect(jsonPath("$[0].outputs[0].pallets[0].code").value(palletCode));

        // Backward trace by serialNo and palletCode
        mvc.perform(get("/api/v1/work-orders/trace").param("serialNo", "TATA-FG-000001").header("Authorization", viewerA.bearer()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].role").value("OUTPUT"))
                .andExpect(jsonPath("$[0].inputs[0].lotNo").value("RM-TRACE-1"));

        mvc.perform(get("/api/v1/work-orders/trace").param("palletCode", palletCode).header("Authorization", viewerA.bearer()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].role").value("OUTPUT"))
                .andExpect(jsonPath("$[0].inputs[0].lotNo").value("RM-TRACE-1"));

        // Scope isolation on trace
        mvc.perform(get("/api/v1/work-orders/trace").param("serialNo", "TATA-FG-000001").header("Authorization", mgrB.bearer()))
                .andExpect(status().isOk()).andExpect(header().string("X-Total-Count", "0")).andExpect(jsonPath("$", empty()));
        mvc.perform(get("/api/v1/work-orders/trace").param("palletCode", palletCode).header("Authorization", mgrB.bearer()))
                .andExpect(status().isOk()).andExpect(header().string("X-Total-Count", "0")).andExpect(jsonPath("$", empty()));

        // Manual serial policy requires explicit serials; PACK policy defers serials
        approvedBom(fgSerialManual, new Object[]{rmLot, "1"});
        UUID woMan = releaseWo(createWo(fgSerialManual, "2"), false);
        exec(mgrA, woMan, "outputs", UUID.randomUUID(), "{\"qty\":2,\"lotNo\":\"FG-MAN-1\"}").andExpect(status().isUnprocessableEntity());
        exec(mgrA, woMan, "outputs", UUID.randomUUID(), "{\"qty\":2,\"lotNo\":\"FG-MAN-1\",\"serials\":[\"M-1\",\"M-2\"]}").andExpect(status().isOk());

        approvedBom(fgSerialPack, new Object[]{rmLot, "1"});
        UUID woPack = releaseWo(createWo(fgSerialPack, "2"), false);
        exec(mgrA, woPack, "outputs", UUID.randomUUID(), "{\"qty\":2,\"lotNo\":\"FG-PK-1\",\"serials\":[\"P-1\",\"P-2\"]}")
                .andExpect(status().isUnprocessableEntity()).andExpect(jsonPath("$.code").value("SERIAL_POLICY_VIOLATION"));
        exec(mgrA, woPack, "outputs", UUID.randomUUID(), "{\"qty\":2,\"lotNo\":\"FG-PK-1\"}").andExpect(status().isOk());
    }

    // ---------------------------------------------------------------- 4. Start, defects, idempotent complete, pagination & scope matrix
    @Test
    void startDefectsIdempotentCompleteAndScopeMatrix() throws Exception {
        stock(rm1, "20", null, null);
        approvedBom(fg, new Object[]{rm1, "1"});
        UUID wo = releaseWo(createWo(fg, "4"), true);

        // Start idempotently
        UUID startKey = UUID.randomUUID();
        mvc.perform(post("/api/v1/work-orders/" + wo + "/start").header("Authorization", mgrA.bearer()).header("Idempotency-Key", startKey.toString()))
                .andExpect(status().isOk()).andExpect(jsonPath("$.status").value("IN_PROGRESS")).andExpect(jsonPath("$.actualStart").exists());
        mvc.perform(post("/api/v1/work-orders/" + wo + "/start").header("Authorization", mgrA.bearer()).header("Idempotency-Key", startKey.toString()))
                .andExpect(status().isOk()).andExpect(jsonPath("$.status").value("IN_PROGRESS"));
        UUID woOther = releaseWo(createWo(fg, "2"), false);
        mvc.perform(post("/api/v1/work-orders/" + woOther + "/start").header("Authorization", mgrA.bearer()).header("Idempotency-Key", startKey.toString()))
                .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("IDEMPOTENCY_KEY_REUSED"));

        // Record defects with idempotency & append-only trigger
        UUID defKey1 = UUID.randomUUID();
        String defBody = "{\"qty\":1,\"defectCode\":\"SCRATCH\",\"severity\":\"MAJOR\",\"note\":\"edge\"}";
        exec(mgrA, wo, "defects", defKey1, defBody)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.duplicate").value(false))
                .andExpect(jsonPath("$.defect.docNo", containsString("WODEF/")))
                .andExpect(jsonPath("$.defect.defectCode").value("SCRATCH"));
        exec(mgrA, wo, "defects", defKey1, defBody)
                .andExpect(status().isOk()).andExpect(jsonPath("$.duplicate").value(true));
        exec(mgrA, wo, "defects", defKey1, "{\"qty\":2,\"defectCode\":\"SCRATCH\"}")
                .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("IDEMPOTENCY_KEY_REUSED"));

        exec(mgrA, wo, "defects", UUID.randomUUID(), "{\"qty\":1,\"defectCode\":\"DENT\",\"severity\":\"MINOR\"}").andExpect(status().isOk());
        exec(mgrA, wo, "defects", UUID.randomUUID(), "{\"qty\":1,\"defectCode\":\"BURR\",\"severity\":\"CRITICAL\"}").andExpect(status().isOk());

        // Paginated GET defects and GET work-orders
        mvc.perform(get("/api/v1/work-orders/" + wo + "/defects").param("page", "0").param("size", "2").header("Authorization", viewerA.bearer()))
                .andExpect(status().isOk()).andExpect(header().string("X-Total-Count", "3")).andExpect(jsonPath("$", hasSize(2)));
        mvc.perform(get("/api/v1/work-orders/" + wo + "/defects").param("page", "1").param("size", "2").header("Authorization", viewerA.bearer()))
                .andExpect(status().isOk()).andExpect(header().string("X-Total-Count", "3")).andExpect(jsonPath("$", hasSize(1)));
        assertThatThrownBy(() -> jdbc.update("update wo.wo_defect set qty = 9 where wo_id = ?", wo)).hasMessageContaining("append-only");

        mvc.perform(get("/api/v1/work-orders").param("page", "0").param("size", "1").header("Authorization", viewerA.bearer()))
                .andExpect(status().isOk()).andExpect(header().string("X-Total-Count", "2")).andExpect(jsonPath("$", hasSize(1)));

        // Scope matrix for WO_RESERVE vs WO_EXECUTE vs WO_VIEW
        User execOnly = userWithPermissions(fa, "WO_VIEW", "WO_EXECUTE");
        mvc.perform(post("/api/v1/work-orders/" + wo + "/reservations").header("Authorization", execOnly.bearer())
                .contentType(MediaType.APPLICATION_JSON).content("{\"warehouseId\":\"" + whA + "\"}")).andExpect(status().isForbidden());
        mvc.perform(post("/api/v1/work-orders/" + wo + "/reservations/release").header("Authorization", execOnly.bearer())
                .contentType(MediaType.APPLICATION_JSON).content("{\"reason\":\"x\"}")).andExpect(status().isForbidden());
        mvc.perform(post("/api/v1/work-orders/" + wo + "/reservations").header("Authorization", viewerA.bearer())
                .contentType(MediaType.APPLICATION_JSON).content("{\"warehouseId\":\"" + whA + "\"}")).andExpect(status().isForbidden());
        mvc.perform(post("/api/v1/work-orders/" + wo + "/reservations").header("Authorization", mgrB.bearer())
                .contentType(MediaType.APPLICATION_JSON).content("{\"warehouseId\":\"" + whA + "\"}")).andExpect(status().isNotFound());
        mvc.perform(get("/api/v1/work-orders/" + wo + "/reservations").header("Authorization", mgrB.bearer())).andExpect(status().isNotFound());
        mvc.perform(get("/api/v1/work-orders/" + wo + "/defects").header("Authorization", mgrB.bearer())).andExpect(status().isNotFound());
        mvc.perform(post("/api/v1/work-orders/" + wo + "/start").header("Authorization", viewerA.bearer())).andExpect(status().isForbidden());
        mvc.perform(post("/api/v1/work-orders/" + wo + "/start").header("Authorization", mgrB.bearer())).andExpect(status().isNotFound());
        exec(viewerA, wo, "defects", UUID.randomUUID(), defBody).andExpect(status().isForbidden());
        exec(mgrB, wo, "defects", UUID.randomUUID(), defBody).andExpect(status().isNotFound());
        mvc.perform(post("/api/v1/work-orders/" + wo + "/reservations")).andExpect(status().isUnauthorized());
        mvc.perform(post("/api/v1/work-orders/" + wo + "/start")).andExpect(status().isUnauthorized());
        mvc.perform(post("/api/v1/work-orders/" + wo + "/defects").contentType(MediaType.APPLICATION_JSON).content(defBody)).andExpect(status().isUnauthorized());
        mvc.perform(get("/api/v1/work-orders/" + wo + "/defects")).andExpect(status().isUnauthorized());
        mvc.perform(get("/api/v1/work-orders/" + wo + "/reservations")).andExpect(status().isUnauthorized());

        // Complete with Idempotency-Key replays cleanly
        exec(mgrA, wo, "issues", UUID.randomUUID(), "{\"warehouseId\":\"" + whA + "\",\"lines\":[{\"lineNo\":1,\"qty\":4,\"binId\":\"" + binA + "\"}]}").andExpect(status().isOk());
        exec(mgrA, wo, "consumptions", UUID.randomUUID(), "{\"lines\":[{\"lineNo\":1,\"qty\":4}]}").andExpect(status().isOk());
        exec(mgrA, wo, "outputs", UUID.randomUUID(), "{\"qty\":4}").andExpect(status().isOk());
        UUID compKey = UUID.randomUUID();
        mvc.perform(post("/api/v1/work-orders/" + wo + "/complete").header("Authorization", mgrA.bearer()).header("Idempotency-Key", compKey.toString()))
                .andExpect(status().isOk()).andExpect(jsonPath("$.status").value("COMPLETED"));
        mvc.perform(post("/api/v1/work-orders/" + wo + "/complete").header("Authorization", mgrA.bearer()).header("Idempotency-Key", compKey.toString()))
                .andExpect(status().isOk()).andExpect(jsonPath("$.status").value("COMPLETED"));
    }
}

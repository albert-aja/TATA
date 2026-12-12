package com.pms.wo;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.empty;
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

@AutoConfigureMockMvc
@Import(TestDecoderConfig.class)
class WorkOrderApiIT extends PostgresIT {

    @Autowired MockMvc mvc;
    @Autowired JdbcTemplate jdbc;

    UUID fa, fb, whA, whB, fg, fgNoBom, fgKg, rm1, rmKg, rawItem, notInFactory, inactiveItem, wsCut;
    User mgrA, mgrB, viewerA, admin;

    @BeforeEach
    void fixture() {
        String tag = UUID.randomUUID().toString().substring(0, 8).toUpperCase();
        UUID org = UUID.randomUUID(), le = UUID.randomUUID();
        jdbc.update("insert into org.organization(id, code, name) values (?, ?, 'O')", org, "OW" + tag);
        jdbc.update("insert into org.legal_entity(id, organization_id, code, name) values (?, ?, ?, 'LE')", le, org, "LW" + tag);
        fa = factory(org, le, "FA" + tag);
        fb = factory(org, le, "FB" + tag);
        whA = warehouse(fa, "WA");
        whB = warehouse(fb, "WB");
        fg = item("FINISHED_GOOD", "PCS", "ACTIVE", true);
        fgNoBom = item("FINISHED_GOOD", "PCS", "ACTIVE", true);
        fgKg = item("FINISHED_GOOD", "KG", "ACTIVE", true);
        rm1 = item("RAW_MATERIAL", "PCS", "ACTIVE", true);
        rmKg = item("RAW_MATERIAL", "KG", "ACTIVE", true);
        rawItem = item("RAW_MATERIAL", "PCS", "ACTIVE", true);
        notInFactory = item("FINISHED_GOOD", "PCS", "ACTIVE", false);
        inactiveItem = item("FINISHED_GOOD", "PCS", "INACTIVE", true);
        wsCut = UUID.randomUUID();
        jdbc.update("insert into org.workstation(id, factory_id, code, name, type) values (?, ?, 'CUT1', 'Saw', 'CUTTING')", wsCut, fa);
        mgrA = TestUsers.create(jdbc, "FACTORY_MANAGER", "FACTORY", fa);
        mgrB = TestUsers.create(jdbc, "FACTORY_MANAGER", "FACTORY", fb);
        viewerA = TestUsers.create(jdbc, "VIEWER", "FACTORY", fa);
        admin = TestUsers.create(jdbc, "SUPER_ADMIN", "ORG", null);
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

    private UUID item(String kind, String uom, String status, boolean activeInFa) {
        UUID id = UUID.randomUUID();
        jdbc.update("insert into item.item(id, code, name, kind, base_uom, status) values (?, ?, 'WO item', ?, ?, ?)", id, "W" + id.toString().substring(0, 10).toUpperCase(), kind, uom, status);
        if (activeInFa) jdbc.update("insert into item.item_factory(id, item_id, factory_id, active) values (?, ?, ?, true)", UUID.randomUUID(), id, fa);
        return id;
    }

    /** Inserts an APPROVED, current BOM version for the item with the given lines {component, qtyPerBase, uom, scrapPct}. */
    private void approvedBom(UUID item, String baseQty, String baseUom, String yield, Object[]... lines) {
        UUID bom = UUID.randomUUID(), version = UUID.randomUUID();
        jdbc.update("insert into bom.bom(id, item_id) values (?, ?)", bom, item);
        jdbc.update("insert into bom.bom_version(id, bom_id, version_no, base_qty, base_uom, yield_pct) values (?, ?, 1, ?::numeric, ?, ?::numeric)", version, bom, baseQty, baseUom, yield);
        int no = 1;
        for (Object[] l : lines) {
            jdbc.update("insert into bom.bom_line(bom_version_id, line_no, component_item_id, qty_per_base, uom, scrap_pct) values (?, ?, ?, ?::numeric, ?, ?::numeric)",
                    version, no++, l[0], l[1], l[2], l[3]);
        }
        jdbc.update("update bom.bom_version set status = 'APPROVED' where id = ?", version);
        jdbc.update("update bom.bom set current_version_id = ? where id = ?", version, bom);
    }

    private UUID approvedRouting(UUID item) {
        UUID routing = UUID.randomUUID(), version = UUID.randomUUID(), op = UUID.randomUUID();
        jdbc.update("insert into rtg.routing(id, item_id) values (?, ?)", routing, item);
        jdbc.update("insert into rtg.routing_version(id, routing_id, version_no) values (?, ?, 1)", version, routing);
        jdbc.update("insert into rtg.routing_operation(id, routing_version_id, seq, name, workstation_type, setup_min, run_min_per_unit, qc_required) values (?, ?, 10, 'Cut', 'CUTTING', 5, 1.5, true)", op, version);
        jdbc.update("insert into rtg.routing_operation(routing_version_id, seq, name, workstation_type, setup_min, run_min_per_unit) values (?, 20, 'Pack', 'PACKING', 0, 0.5)", version);
        jdbc.update("update rtg.routing_version set status = 'APPROVED' where id = ?", version);
        jdbc.update("update rtg.routing set current_version_id = ? where id = ?", version, routing);
        jdbc.update("insert into rtg.operation_assignment(routing_operation_id, factory_id, workstation_id) values (?, ?, ?)", op, fa, wsCut);
        return version;
    }

    private static String body(UUID factory, UUID item, String qty, String uom, String extra, Long version) {
        return "{\"factoryId\":\"" + factory + "\",\"itemId\":\"" + item + "\",\"plannedQty\":" + qty + ",\"uom\":\"" + uom + "\"" + (extra == null ? "" : "," + extra)
                + (version == null ? "" : ",\"version\":" + version) + "}";
    }

    private ResultActions createRaw(User u, String body) throws Exception {
        return mvc.perform(post("/api/v1/work-orders").header("Authorization", u.bearer()).contentType(MediaType.APPLICATION_JSON).content(body));
    }

    private UUID create(User u, UUID item, String qty) throws Exception {
        String json = createRaw(u, body(fa, item, qty, "PCS", null, null)).andExpect(status().isCreated()).andExpect(jsonPath("$.status").value("DRAFT")).andReturn().getResponse().getContentAsString();
        return UUID.fromString(json.replaceAll(".*?\"id\":\"([0-9a-f-]{36})\".*", "$1"));
    }

    private ResultActions act(User u, UUID id, String action, String json) throws Exception {
        var req = post("/api/v1/work-orders/" + id + "/" + action).header("Authorization", u.bearer());
        return json == null ? mvc.perform(req) : mvc.perform(req.contentType(MediaType.APPLICATION_JSON).content(json));
    }

    private String statusOf(UUID id) { return jdbc.queryForObject("select status from wo.work_order where id = ?", String.class, id); }

    // ---------------------------------------------------------------- create / validation
    @Test void createDraftGetsANumberAndHistory() throws Exception {
        UUID id = create(mgrA, fg, "100");
        mvc.perform(get("/api/v1/work-orders/" + id).header("Authorization", viewerA.bearer())).andExpect(status().isOk())
           .andExpect(jsonPath("$.no", matchesPattern("WO/.+/\\d{2}/\\d{4}/\\d{4}"))).andExpect(jsonPath("$.priority").value(5))
           .andExpect(jsonPath("$.history", hasSize(1))).andExpect(jsonPath("$.history[0].toStatus").value("DRAFT"))
           .andExpect(jsonPath("$.operations", empty())).andExpect(jsonPath("$.requirements", empty()));
        assertThat(jdbc.queryForObject("select count(*) from audit.audit_log where action = 'WORK_ORDER_CREATED' and entity_id = ?", Integer.class, id)).isEqualTo(1);
    }

    @Test void plannedQuantityIsConvertedToTheItemBaseUnit() throws Exception {
        createRaw(mgrA, body(fa, fgKg, "2500", "G", null, null)).andExpect(status().isCreated()).andExpect(jsonPath("$.plannedBaseQty").value(2.5));
    }

    @Test void invalidRequestsAreRejected() throws Exception {
        createRaw(mgrA, body(fa, rawItem, "1", "PCS", null, null)).andExpect(status().isUnprocessableEntity()).andExpect(jsonPath("$.message", containsString("can be produced")));
        createRaw(mgrA, body(fa, inactiveItem, "1", "PCS", null, null)).andExpect(status().isUnprocessableEntity()).andExpect(jsonPath("$.message", containsString("inactive")));
        createRaw(mgrA, body(fa, notInFactory, "1", "PCS", null, null)).andExpect(status().isUnprocessableEntity()).andExpect(jsonPath("$.message", containsString("not active in this factory")));
        createRaw(mgrA, body(fa, fg, "0", "PCS", null, null)).andExpect(status().isUnprocessableEntity());
        createRaw(mgrA, body(fa, fg, "1", "KG", null, null)).andExpect(status().isUnprocessableEntity()).andExpect(jsonPath("$.message", containsString("cannot be converted")));
        createRaw(mgrA, body(fa, fg, "1", "PCS", "\"plannedStart\":\"2026-12-20\",\"plannedEnd\":\"2026-12-10\"", null)).andExpect(status().isUnprocessableEntity());
        createRaw(mgrA, body(fa, fg, "1", "PCS", "\"outputWarehouseId\":\"" + whB + "\"", null)).andExpect(status().isUnprocessableEntity()).andExpect(jsonPath("$.message", containsString("another factory")));
        createRaw(mgrA, body(fa, fg, "1", "PCS", "\"priority\":10", null)).andExpect(status().isBadRequest());
        createRaw(mgrA, body(fa, fg, "1", "PCS", "\"outputWarehouseId\":\"" + whA + "\"", null)).andExpect(status().isCreated());
    }

    @Test void scopeAndPermissions() throws Exception {
        createRaw(mgrB, body(fa, fg, "1", "PCS", null, null)).andExpect(status().isNotFound());   // factory A invisible to B
        createRaw(viewerA, body(fa, fg, "1", "PCS", null, null)).andExpect(status().isForbidden()); // can view, not manage
        UUID id = create(mgrA, fg, "5");
        mvc.perform(get("/api/v1/work-orders/" + id).header("Authorization", mgrB.bearer())).andExpect(status().isNotFound());
        mvc.perform(get("/api/v1/work-orders").header("Authorization", mgrB.bearer())).andExpect(status().isOk()).andExpect(jsonPath("$[*].id", not(hasItem(id.toString()))));
        mvc.perform(get("/api/v1/work-orders").header("Authorization", viewerA.bearer())).andExpect(status().isOk()).andExpect(jsonPath("$[*].id", hasItem(id.toString())));
        mvc.perform(get("/api/v1/work-orders?status=BOGUS").header("Authorization", admin.bearer())).andExpect(status().isUnprocessableEntity());
        mvc.perform(get("/api/v1/work-orders")).andExpect(status().isUnauthorized());
    }

    @Test void onlyADraftCanBeEditedAndStaleVersionsAreRejected() throws Exception {
        UUID id = create(mgrA, fg, "5");
        mvc.perform(put("/api/v1/work-orders/" + id).header("Authorization", mgrA.bearer()).contentType(MediaType.APPLICATION_JSON).content(body(fa, fg, "8", "PCS", "\"priority\":2", 0L)))
           .andExpect(status().isOk()).andExpect(jsonPath("$.plannedQty").value(8)).andExpect(jsonPath("$.priority").value(2)).andExpect(jsonPath("$.version").value(1));
        mvc.perform(put("/api/v1/work-orders/" + id).header("Authorization", mgrA.bearer()).contentType(MediaType.APPLICATION_JSON).content(body(fa, fg, "9", "PCS", null, 0L)))
           .andExpect(status().isConflict());
        mvc.perform(put("/api/v1/work-orders/" + id).header("Authorization", mgrA.bearer()).contentType(MediaType.APPLICATION_JSON).content(body(fb, fg, "9", "PCS", null, 1L)))
           .andExpect(status().isUnprocessableEntity());
        approvedBom(fg, "1", "PCS", "100", new Object[]{rm1, "1", "PCS", "0"});
        act(mgrA, id, "release", null).andExpect(status().isOk());
        mvc.perform(put("/api/v1/work-orders/" + id).header("Authorization", mgrA.bearer()).contentType(MediaType.APPLICATION_JSON).content(body(fa, fg, "9", "PCS", null, 2L)))
           .andExpect(status().isConflict());
    }

    // ---------------------------------------------------------------- release snapshot
    @Test void releaseSnapshotsBomAndRoutingAndScalesRequirements() throws Exception {
        // 1 PCS needs 2 PCS rm1 with 10% scrap, yield 90%  =>  2 / 0.9 / 0.9 per unit; 500 G rmKg per unit (base KG) with yield 90% => 0.5 / 0.9
        approvedBom(fg, "1", "PCS", "90", new Object[]{rm1, "2", "PCS", "10"}, new Object[]{rmKg, "500", "G", "0"});
        UUID routingVersion = approvedRouting(fg);
        UUID id = create(mgrA, fg, "100");
        act(viewerA, id, "release", null).andExpect(status().isForbidden());
        act(mgrA, id, "release", null).andExpect(status().isOk()).andExpect(jsonPath("$.status").value("RELEASED"))
           .andExpect(jsonPath("$.requirements", hasSize(2)))
           .andExpect(jsonPath("$.requirements[0].requiredQty").value(246.9136)).andExpect(jsonPath("$.requirements[0].uom").value("PCS"))
           .andExpect(jsonPath("$.requirements[1].requiredQty").value(55.5556)).andExpect(jsonPath("$.requirements[1].uom").value("KG"))
           .andExpect(jsonPath("$.operations", hasSize(2))).andExpect(jsonPath("$.operations[0].plannedMinutes").value(155))
           .andExpect(jsonPath("$.operations[0].workstationCode").value("CUT1")).andExpect(jsonPath("$.operations[0].qcRequired").value(true))
           .andExpect(jsonPath("$.operations[1].workstationId").doesNotExist()).andExpect(jsonPath("$.operations[1].plannedMinutes").value(50))
           .andExpect(jsonPath("$.routingVersionId").value(routingVersion.toString())).andExpect(jsonPath("$.history", hasSize(2)));
        // later BOM / routing changes never alter the released order
        UUID snapshot = jdbc.queryForObject("select bom_version_id from wo.work_order where id = ?", UUID.class, id);
        UUID currentBom = jdbc.queryForObject("select current_version_id from bom.bom where item_id = ?", UUID.class, fg);
        assertThat(snapshot).isEqualTo(currentBom);
        jdbc.update("update bom.bom set current_version_id = null where item_id = ?", fg);
        mvc.perform(get("/api/v1/work-orders/" + id).header("Authorization", mgrA.bearer())).andExpect(jsonPath("$.requirements", hasSize(2))).andExpect(jsonPath("$.bomVersionId").value(snapshot.toString()));
    }

    @Test void releaseWithoutRoutingGivesNoOperations() throws Exception {
        approvedBom(fg, "10", "PCS", "100", new Object[]{rm1, "2", "PCS", "0"});
        UUID id = create(mgrA, fg, "50");
        act(mgrA, id, "release", null).andExpect(status().isOk()).andExpect(jsonPath("$.requirements[0].requiredQty").value(10))
           .andExpect(jsonPath("$.operations", empty())).andExpect(jsonPath("$.routingVersionId").doesNotExist());
    }

    @Test void releaseNeedsAnApprovedBomAndLeavesNothingBehind() throws Exception {
        UUID id = create(mgrA, fgNoBom, "5");
        act(mgrA, id, "release", null).andExpect(status().isUnprocessableEntity()).andExpect(jsonPath("$.message", containsString("no approved BOM")));
        assertThat(statusOf(id)).isEqualTo("DRAFT");
        approvedBom(fgNoBom, "1", "PCS", "100", new Object[]{rm1, "1", "PCS", "0"});
        jdbc.update("update item.item set status = 'INACTIVE' where id = ?", rm1);
        act(mgrA, id, "release", null).andExpect(status().isUnprocessableEntity()).andExpect(jsonPath("$.message", containsString("inactive")));
        assertThat(jdbc.queryForObject("select count(*) from wo.wo_material_requirement where wo_id = ?", Integer.class, id)).isZero();
        assertThat(statusOf(id)).isEqualTo("DRAFT");
        act(mgrA, id, "release", null).andExpect(status().isUnprocessableEntity());
    }

    @Test void releasingTwiceOrConcurrentlyHasOneWinner() throws Exception {
        approvedBom(fg, "1", "PCS", "100", new Object[]{rm1, "1", "PCS", "0"});
        UUID id = create(mgrA, fg, "5");
        User second = TestUsers.create(jdbc, "FACTORY_MANAGER", "FACTORY", fa);
        var pool = Executors.newFixedThreadPool(2);
        try {
            Callable<Integer> a = () -> act(mgrA, id, "release", null).andReturn().getResponse().getStatus();
            Callable<Integer> b = () -> act(second, id, "release", null).andReturn().getResponse().getStatus();
            List<Integer> codes = pool.invokeAll(List.of(a, b)).stream().map(f -> { try { return f.get(); } catch (Exception e) { throw new RuntimeException(e); } }).toList();
            assertThat(codes).containsExactlyInAnyOrder(200, 409);
        } finally {
            pool.shutdownNow();
        }
        assertThat(jdbc.queryForObject("select count(*) from wo.wo_material_requirement where wo_id = ?", Integer.class, id)).isEqualTo(1);
        act(mgrA, id, "release", null).andExpect(status().isConflict());
    }

    // ---------------------------------------------------------------- hold / resume / cancel
    @Test void holdResumeAndCancelFollowTheLifecycleAndKeepHistory() throws Exception {
        approvedBom(fg, "1", "PCS", "100", new Object[]{rm1, "1", "PCS", "0"});
        UUID id = create(mgrA, fg, "5");
        act(mgrA, id, "hold", "{\"reason\":\"x\"}").andExpect(status().isConflict());                 // not released yet
        act(mgrA, id, "release", null).andExpect(status().isOk());
        act(mgrA, id, "hold", "{\"reason\":\"\"}").andExpect(status().isBadRequest());
        act(viewerA, id, "hold", "{\"reason\":\"material late\"}").andExpect(status().isForbidden());
        act(mgrA, id, "hold", "{\"reason\":\"material late\"}").andExpect(status().isOk()).andExpect(jsonPath("$.status").value("ON_HOLD")).andExpect(jsonPath("$.statusReason").value("material late"));
        act(mgrA, id, "release", null).andExpect(status().isConflict());
        act(mgrA, id, "resume", null).andExpect(status().isOk()).andExpect(jsonPath("$.status").value("RELEASED"));
        act(mgrA, id, "cancel", "{\"reason\":\"customer cancelled\"}").andExpect(status().isOk()).andExpect(jsonPath("$.status").value("CANCELLED"));
        act(mgrA, id, "cancel", "{\"reason\":\"again\"}").andExpect(status().isConflict());
        mvc.perform(get("/api/v1/work-orders/" + id).header("Authorization", mgrA.bearer()))
           .andExpect(jsonPath("$.history[*].toStatus").value(org.hamcrest.Matchers.contains("DRAFT", "RELEASED", "ON_HOLD", "RELEASED", "CANCELLED")));
    }

    @Test void aDraftCanBeCancelledButIssuedOrRunningOrdersCannot() throws Exception {
        UUID draft = create(mgrA, fg, "5");
        act(mgrA, draft, "cancel", "{\"reason\":\"duplicate\"}").andExpect(status().isOk());
        approvedBom(fgNoBom, "1", "PCS", "100", new Object[]{rm1, "1", "PCS", "0"});
        UUID released = create(mgrA, fgNoBom, "5");
        act(mgrA, released, "release", null).andExpect(status().isOk());
        jdbc.update("update wo.wo_material_requirement set issued_qty = 1 where wo_id = ?", released);
        act(mgrA, released, "cancel", "{\"reason\":\"oops\"}").andExpect(status().isConflict()).andExpect(jsonPath("$.message", containsString("still issued")));
        jdbc.update("update wo.wo_material_requirement set issued_qty = 0 where wo_id = ?", released);
        jdbc.update("update wo.work_order set status = 'IN_PROGRESS' where id = ?", released);
        act(mgrA, released, "cancel", "{\"reason\":\"oops\"}").andExpect(status().isConflict());
        act(mgrA, released, "hold", "{\"reason\":\"x\"}").andExpect(status().isOk()).andExpect(jsonPath("$.status").value("ON_HOLD"));
        act(mgrA, released, "resume", null).andExpect(status().isOk()).andExpect(jsonPath("$.status").value("IN_PROGRESS"));
    }

    @Test void orgWideAdminSeesEveryFactory() throws Exception {
        UUID id = create(mgrA, fg, "5");
        mvc.perform(get("/api/v1/work-orders?factoryId=" + fa + "&q=" + "WO/").header("Authorization", admin.bearer())).andExpect(status().isOk()).andExpect(jsonPath("$[*].id", hasItem(id.toString())));
        mvc.perform(get("/api/v1/work-orders/" + id).header("Authorization", admin.bearer())).andExpect(status().isOk());
    }
}

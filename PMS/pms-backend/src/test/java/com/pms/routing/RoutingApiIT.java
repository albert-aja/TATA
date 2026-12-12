package com.pms.routing;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.hasSize;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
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
class RoutingApiIT extends PostgresIT {

    @Autowired MockMvc mvc;
    @Autowired JdbcTemplate jdbc;

    UUID fa, fb, fg, semi, rawItem, wsCutA, wsCutA2, wsPackA, wsCutB, wsCutInactive, wsNoType;
    User author, approver, mgrA, mgrB, viewer;

    @BeforeEach
    void fixture() {
        String tag = UUID.randomUUID().toString().substring(0, 8).toUpperCase();
        UUID org = UUID.randomUUID(), le = UUID.randomUUID();
        jdbc.update("insert into org.organization(id, code, name) values (?, ?, 'O')", org, "OR" + tag);
        jdbc.update("insert into org.legal_entity(id, organization_id, code, name) values (?, ?, ?, 'LE')", le, org, "LR" + tag);
        fa = factory(org, le, "FA" + tag);
        fb = factory(org, le, "FB" + tag);
        fg = item("FINISHED_GOOD");
        semi = item("SEMI_FINISHED");
        rawItem = item("RAW_MATERIAL");
        wsCutA = workstation(fa, "CUT1", "cutting", true);
        wsCutA2 = workstation(fa, "CUT2", "CUTTING", true);
        wsPackA = workstation(fa, "PACK1", "PACKING", true);
        wsCutB = workstation(fb, "CUT1", "CUTTING", true);
        wsCutInactive = workstation(fa, "CUT9", "CUTTING", false);
        wsNoType = workstation(fa, "MISC", null, true);
        author = TestUsers.create(jdbc, "SUPER_ADMIN", "ORG", null);
        approver = TestUsers.create(jdbc, "SUPER_ADMIN", "ORG", null);
        mgrA = TestUsers.create(jdbc, "FACTORY_MANAGER", "FACTORY", fa);
        mgrB = TestUsers.create(jdbc, "FACTORY_MANAGER", "FACTORY", fb);
        viewer = TestUsers.create(jdbc, "VIEWER", "ORG", null);
    }

    private UUID factory(UUID org, UUID le, String code) {
        UUID id = UUID.randomUUID();
        jdbc.update("insert into org.factory(id, organization_id, legal_entity_id, code, name) values (?, ?, ?, ?, 'F')", id, org, le, code);
        return id;
    }

    private UUID workstation(UUID factory, String code, String type, boolean active) {
        UUID id = UUID.randomUUID();
        jdbc.update("insert into org.workstation(id, factory_id, code, name, type, active) values (?, ?, ?, 'WS', ?, ?)", id, factory, code, type, active);
        return id;
    }

    private UUID item(String kind) {
        UUID id = UUID.randomUUID();
        jdbc.update("insert into item.item(id, code, name, kind, base_uom) values (?, ?, 'Routing item', ?, 'PCS')", id, "R" + id.toString().substring(0, 10).toUpperCase(), kind);
        return id;
    }

    private static String op(int seq, String type, String run) {
        return "{\"seq\":" + seq + ",\"name\":\"Step " + seq + "\",\"workstationType\":\"" + type + "\",\"setupMin\":5,\"runMinPerUnit\":" + run + "}";
    }

    private static String content(Long version, String... ops) {
        return "{\"changeNote\":\"n\"" + (version == null ? "" : ",\"version\":" + version) + ",\"operations\":[" + String.join(",", ops) + "]}";
    }

    private ResultActions createRaw(User u, UUID item, String... ops) throws Exception {
        return mvc.perform(post("/api/v1/routings").header("Authorization", u.bearer()).contentType(MediaType.APPLICATION_JSON)
                .content("{\"itemId\":\"" + item + "\",\"content\":" + content(null, ops) + "}"));
    }

    private UUID routingOf(UUID item) {
        return jdbc.queryForObject("select id from rtg.routing where item_id = ?", UUID.class, item);
    }

    private UUID create(User u, UUID item, String... ops) throws Exception {
        createRaw(u, item, ops).andExpect(status().isCreated()).andExpect(jsonPath("$.versionNo").value(1)).andExpect(jsonPath("$.status").value("DRAFT"));
        return routingOf(item);
    }

    private ResultActions act(User u, UUID routing, int no, String action, String json) throws Exception {
        var req = post("/api/v1/routings/" + routing + "/versions/" + no + "/" + action).header("Authorization", u.bearer());
        return json == null ? mvc.perform(req) : mvc.perform(req.contentType(MediaType.APPLICATION_JSON).content(json));
    }

    private UUID approved(UUID item, String... ops) throws Exception {
        UUID routing = create(author, item, ops);
        act(author, routing, 1, "submit", null).andExpect(status().isOk());
        act(approver, routing, 1, "approve", null).andExpect(status().isOk());
        return routing;
    }

    private String statusOf(UUID routing, int no) {
        return jdbc.queryForObject("select status from rtg.routing_version where routing_id = ? and version_no = ?", String.class, routing, no);
    }

    private ResultActions assign(User u, UUID routing, int no, int seq, UUID factory, UUID workstation) throws Exception {
        return mvc.perform(put("/api/v1/routings/" + routing + "/versions/" + no + "/operations/" + seq + "/assignments/" + factory)
                .header("Authorization", u.bearer()).contentType(MediaType.APPLICATION_JSON).content("{\"workstationId\":\"" + workstation + "\"}"));
    }

    // ---------------------------------------------------------------- create / validation
    @Test void createBuildsRoutingWithDraftVersionOne() throws Exception {
        UUID routing = create(author, fg, op(10, "cutting", "1.5"), op(20, "PACKING", "0.5"));
        mvc.perform(get("/api/v1/routings/" + routing + "/versions/1").header("Authorization", viewer.bearer())).andExpect(status().isOk())
           .andExpect(jsonPath("$.operations", hasSize(2))).andExpect(jsonPath("$.operations[0].workstationType").value("CUTTING"))
           .andExpect(jsonPath("$.operations[0].runMinPerUnit").value(1.5));
        mvc.perform(get("/api/v1/routings").header("Authorization", viewer.bearer())).andExpect(status().isOk());
        assertThat(jdbc.queryForObject("select count(*) from audit.audit_log where action = 'ROUTING_CREATED' and entity_id = ?", Integer.class, routing)).isEqualTo(1);
    }

    @Test void invalidContentIsRejected() throws Exception {
        create(author, semi, op(10, "CUTTING", "1"));
        createRaw(author, semi, op(10, "CUTTING", "1")).andExpect(status().isConflict());
        createRaw(author, rawItem, op(10, "CUTTING", "1")).andExpect(status().isUnprocessableEntity()).andExpect(jsonPath("$.message", containsString("finished or semi-finished")));
        createRaw(author, fg, op(10, "CUTTING", "1"), op(10, "PACKING", "1")).andExpect(status().isUnprocessableEntity()).andExpect(jsonPath("$.message", containsString("used twice")));
        createRaw(author, fg, op(10, "CUTTING", "-1")).andExpect(status().isUnprocessableEntity());
        createRaw(author, fg, op(10, " ", "1")).andExpect(status().isBadRequest());
        createRaw(author, fg, op(0, "CUTTING", "1")).andExpect(status().isBadRequest());
        createRaw(author, fg).andExpect(status().isBadRequest());
        assertThat(jdbc.queryForObject("select count(*) from rtg.routing where item_id = ?", Integer.class, fg)).isZero();
    }

    @Test void permissionsAndScope() throws Exception {
        createRaw(viewer, fg, op(10, "CUTTING", "1")).andExpect(status().isForbidden());
        createRaw(mgrA, fg, op(10, "CUTTING", "1")).andExpect(status().isForbidden());
        mvc.perform(get("/api/v1/routings").header("Authorization", mgrA.bearer())).andExpect(status().isOk());
        mvc.perform(get("/api/v1/routings")).andExpect(status().isUnauthorized());
    }

    // ---------------------------------------------------------------- draft + approval (same rules as BOM)
    @Test void onlyTheAuthorEditsAndOnlyWhileDraftWithOptimisticLock() throws Exception {
        UUID routing = create(author, fg, op(10, "CUTTING", "1"));
        String url = "/api/v1/routings/" + routing + "/versions/1";
        mvc.perform(put(url).header("Authorization", approver.bearer()).contentType(MediaType.APPLICATION_JSON).content(content(0L, op(10, "CUTTING", "2")))).andExpect(status().isForbidden());
        mvc.perform(put(url).header("Authorization", author.bearer()).contentType(MediaType.APPLICATION_JSON).content(content(0L, op(10, "CUTTING", "2"), op(20, "PACKING", "1"))))
           .andExpect(status().isOk()).andExpect(jsonPath("$.operations", hasSize(2))).andExpect(jsonPath("$.version").value(1));
        mvc.perform(put(url).header("Authorization", author.bearer()).contentType(MediaType.APPLICATION_JSON).content(content(0L, op(10, "CUTTING", "3")))).andExpect(status().isConflict());
        act(author, routing, 1, "submit", null).andExpect(status().isOk()).andExpect(jsonPath("$.status").value("IN_REVIEW"));
        mvc.perform(put(url).header("Authorization", author.bearer()).contentType(MediaType.APPLICATION_JSON).content(content(2L, op(10, "CUTTING", "3")))).andExpect(status().isConflict());
        act(approver, routing, 1, "submit", null).andExpect(status().isForbidden());
    }

    @Test void discardingTheOnlyDraftRemovesTheRouting() throws Exception {
        UUID routing = create(author, fg, op(10, "CUTTING", "1"));
        mvc.perform(delete("/api/v1/routings/" + routing + "/versions/1").header("Authorization", approver.bearer())).andExpect(status().isForbidden());
        mvc.perform(delete("/api/v1/routings/" + routing + "/versions/1").header("Authorization", author.bearer())).andExpect(status().isNoContent());
        assertThat(jdbc.queryForObject("select count(*) from rtg.routing where id = ?", Integer.class, routing)).isZero();
    }

    @Test void submitterCannotApproveAndAnotherPersonMakesItCurrent() throws Exception {
        UUID routing = create(author, fg, op(10, "CUTTING", "1"));
        act(author, routing, 1, "submit", null).andExpect(status().isOk());
        act(author, routing, 1, "approve", null).andExpect(status().isForbidden());
        act(approver, routing, 1, "approve", "{\"note\":\"ok\"}").andExpect(status().isOk()).andExpect(jsonPath("$.status").value("APPROVED"))
           .andExpect(jsonPath("$.approvedBy").value(approver.profileId().toString()));
        mvc.perform(get("/api/v1/routings/" + routing).header("Authorization", viewer.bearer())).andExpect(jsonPath("$.currentVersionNo").value(1));
        act(approver, routing, 1, "approve", null).andExpect(status().isConflict());
        act(mgrA, routing, 1, "approve", null).andExpect(status().isForbidden());
    }

    @Test void rejectNeedsANoteAndSendsItBackToDraft() throws Exception {
        UUID routing = create(author, fg, op(10, "CUTTING", "1"));
        act(author, routing, 1, "submit", null).andExpect(status().isOk());
        act(approver, routing, 1, "reject", "{\"note\":\"\"}").andExpect(status().isBadRequest());
        act(approver, routing, 1, "reject", "{\"note\":\"times wrong\"}").andExpect(status().isOk()).andExpect(jsonPath("$.status").value("DRAFT"))
           .andExpect(jsonPath("$.decisionNote").value("times wrong"));
    }

    @Test void approvedVersionsAreImmutableAndNewVersionSupersedesTheOld() throws Exception {
        UUID routing = approved(fg, op(10, "CUTTING", "1"));
        mvc.perform(put("/api/v1/routings/" + routing + "/versions/1").header("Authorization", author.bearer()).contentType(MediaType.APPLICATION_JSON)
                .content(content(3L, op(10, "CUTTING", "9")))).andExpect(status().isConflict());
        mvc.perform(post("/api/v1/routings/" + routing + "/versions").header("Authorization", author.bearer())).andExpect(status().isCreated())
           .andExpect(jsonPath("$.versionNo").value(2)).andExpect(jsonPath("$.operations", hasSize(1)));
        mvc.perform(post("/api/v1/routings/" + routing + "/versions").header("Authorization", author.bearer())).andExpect(status().isConflict());
        mvc.perform(put("/api/v1/routings/" + routing + "/versions/2").header("Authorization", author.bearer()).contentType(MediaType.APPLICATION_JSON)
                .content(content(0L, op(10, "CUTTING", "2"), op(20, "PACKING", "1")))).andExpect(status().isOk());
        act(author, routing, 2, "submit", null).andExpect(status().isOk());
        act(approver, routing, 2, "approve", null).andExpect(status().isOk());
        assertThat(statusOf(routing, 1)).isEqualTo("SUPERSEDED");
        assertThat(statusOf(routing, 2)).isEqualTo("APPROVED");
    }

    @Test void concurrentApprovalsHaveOneWinner() throws Exception {
        UUID routing = create(author, fg, op(10, "CUTTING", "1"));
        act(author, routing, 1, "submit", null).andExpect(status().isOk());
        User second = TestUsers.create(jdbc, "SUPER_ADMIN", "ORG", null);
        var pool = Executors.newFixedThreadPool(2);
        try {
            Callable<Integer> a = () -> act(approver, routing, 1, "approve", null).andReturn().getResponse().getStatus();
            Callable<Integer> b = () -> act(second, routing, 1, "approve", null).andReturn().getResponse().getStatus();
            List<Integer> codes = pool.invokeAll(List.of(a, b)).stream().map(f -> { try { return f.get(); } catch (Exception e) { throw new RuntimeException(e); } }).toList();
            assertThat(codes).containsExactlyInAnyOrder(200, 409);
        } finally {
            pool.shutdownNow();
        }
        assertThat(jdbc.queryForObject("select count(*) from rtg.routing_version where routing_id = ? and status = 'APPROVED'", Integer.class, routing)).isEqualTo(1);
    }

    @Test void retireClearsTheCurrentVersion() throws Exception {
        UUID routing = approved(fg, op(10, "CUTTING", "1"));
        act(mgrA, routing, 1, "retire", null).andExpect(status().isForbidden());
        act(author, routing, 1, "retire", null).andExpect(status().isOk());
        assertThat(statusOf(routing, 1)).isEqualTo("RETIRED");
        mvc.perform(get("/api/v1/routings/" + routing).header("Authorization", viewer.bearer())).andExpect(jsonPath("$.currentVersionId").doesNotExist());
    }

    // ---------------------------------------------------------------- workstation assignment
    @Test void factoryManagerAssignsAMatchingWorkstationOnTheApprovedVersion() throws Exception {
        UUID routing = approved(fg, op(10, "CUTTING", "1"), op(20, "PACKING", "1"));
        assign(mgrA, routing, 1, 10, fa, wsCutA).andExpect(status().isOk())
           .andExpect(jsonPath("$.operations[0].assignments", hasSize(1))).andExpect(jsonPath("$.operations[0].assignments[0].workstationCode").value("CUT1"));
        assign(mgrA, routing, 1, 10, fa, wsCutA2).andExpect(status().isOk()).andExpect(jsonPath("$.operations[0].assignments[0].workstationCode").value("CUT2"));
        assign(mgrA, routing, 1, 20, fa, wsPackA).andExpect(status().isOk());
        mvc.perform(delete("/api/v1/routings/" + routing + "/versions/1/operations/20/assignments/" + fa).header("Authorization", mgrA.bearer()))
           .andExpect(status().isOk()).andExpect(jsonPath("$.operations[1].assignments", hasSize(0)));
        mvc.perform(delete("/api/v1/routings/" + routing + "/versions/1/operations/20/assignments/" + fa).header("Authorization", mgrA.bearer())).andExpect(status().isNotFound());
        assertThat(jdbc.queryForObject("select count(*) from audit.audit_log where action = 'ROUTING_ASSIGNMENT_SET' and factory_id = ?", Integer.class, fa)).isEqualTo(3);
    }

    @Test void assignmentRulesAreEnforced() throws Exception {
        UUID routing = approved(fg, op(10, "CUTTING", "1"));
        assign(mgrA, routing, 1, 10, fa, wsPackA).andExpect(status().isUnprocessableEntity()).andExpect(jsonPath("$.message", containsString("needs CUTTING")));
        assign(mgrA, routing, 1, 10, fa, wsNoType).andExpect(status().isUnprocessableEntity());
        assign(mgrA, routing, 1, 10, fa, wsCutInactive).andExpect(status().isUnprocessableEntity()).andExpect(jsonPath("$.message", containsString("inactive")));
        assign(mgrA, routing, 1, 10, fa, wsCutB).andExpect(status().isUnprocessableEntity()).andExpect(jsonPath("$.message", containsString("does not belong")));
        assign(mgrA, routing, 1, 10, fa, UUID.randomUUID()).andExpect(status().isUnprocessableEntity());
        assign(mgrA, routing, 1, 99, fa, wsCutA).andExpect(status().isNotFound());
        assertThat(jdbc.queryForObject("""
                select count(*) from rtg.operation_assignment a join rtg.routing_operation o on o.id = a.routing_operation_id
                  join rtg.routing_version v on v.id = o.routing_version_id where v.routing_id = ?""", Integer.class, routing)).isZero();
    }

    @Test void assignmentIsScopedToTheFactoryAndNeedsThePermission() throws Exception {
        UUID routing = approved(fg, op(10, "CUTTING", "1"));
        assign(mgrB, routing, 1, 10, fa, wsCutA).andExpect(status().isNotFound());     // factory A not visible to B's manager
        assign(viewer, routing, 1, 10, fa, wsCutA).andExpect(status().isForbidden());  // can view, cannot assign
        assign(mgrB, routing, 1, 10, fb, wsCutB).andExpect(status().isOk());
        // factory A's manager does not see factory B's assignment, the org-wide viewer sees it
        mvc.perform(get("/api/v1/routings/" + routing + "/versions/1").header("Authorization", mgrA.bearer())).andExpect(jsonPath("$.operations[0].assignments", hasSize(0)));
        mvc.perform(get("/api/v1/routings/" + routing + "/versions/1").header("Authorization", viewer.bearer())).andExpect(jsonPath("$.operations[0].assignments", hasSize(1)));
    }

    @Test void assignmentOnlyOnTheApprovedVersion() throws Exception {
        UUID routing = create(author, fg, op(10, "CUTTING", "1"));
        assign(mgrA, routing, 1, 10, fa, wsCutA).andExpect(status().isConflict());
    }

    @Test void workstationListIsScopedToVisibleFactories() throws Exception {
        mvc.perform(get("/api/v1/routings/workstations?factoryId=" + fa).header("Authorization", mgrA.bearer())).andExpect(status().isOk())
           .andExpect(jsonPath("$", hasSize(5)));
        mvc.perform(get("/api/v1/routings/workstations?factoryId=" + fa).header("Authorization", mgrB.bearer())).andExpect(status().isNotFound());
    }
}

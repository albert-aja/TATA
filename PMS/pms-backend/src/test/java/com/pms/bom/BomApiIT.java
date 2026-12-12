package com.pms.bom;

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
class BomApiIT extends PostgresIT {

    @Autowired MockMvc mvc;
    @Autowired JdbcTemplate jdbc;

    UUID factory, fg, semi, rm1, rm2, rm3, inactive, byProduct;
    User author, approver, factoryMgr, viewer;

    @BeforeEach
    void fixture() {
        String tag = UUID.randomUUID().toString().substring(0, 8).toUpperCase();
        UUID org = UUID.randomUUID(), le = UUID.randomUUID();
        factory = UUID.randomUUID();
        jdbc.update("insert into org.organization(id, code, name) values (?, ?, 'O')", org, "OB" + tag);
        jdbc.update("insert into org.legal_entity(id, organization_id, code, name) values (?, ?, ?, 'LE')", le, org, "LB" + tag);
        jdbc.update("insert into org.factory(id, organization_id, legal_entity_id, code, name) values (?, ?, ?, ?, 'F')", factory, org, le, "FB" + tag);
        fg = item("FINISHED_GOOD", "ACTIVE");
        semi = item("SEMI_FINISHED", "ACTIVE");
        rm1 = item("RAW_MATERIAL", "ACTIVE");
        rm2 = item("RAW_MATERIAL", "ACTIVE");
        rm3 = item("RAW_MATERIAL", "ACTIVE");
        inactive = item("RAW_MATERIAL", "INACTIVE");
        byProduct = item("BY_PRODUCT", "ACTIVE");
        author = TestUsers.create(jdbc, "SUPER_ADMIN", "ORG", null);
        approver = TestUsers.create(jdbc, "SUPER_ADMIN", "ORG", null);
        factoryMgr = TestUsers.create(jdbc, "FACTORY_MANAGER", "FACTORY", factory);
        viewer = TestUsers.create(jdbc, "VIEWER", "ORG", null);
    }

    private UUID item(String kind, String status) {
        UUID id = UUID.randomUUID();
        jdbc.update("insert into item.item(id, code, name, kind, base_uom, status) values (?, ?, 'BOM item', ?, 'PCS', ?)",
                id, "B" + id.toString().substring(0, 10).toUpperCase(), kind, status);
        return id;
    }

    private static String line(UUID component, String qty) {
        return "{\"componentItemId\":\"" + component + "\",\"qtyPerBase\":" + qty + ",\"uom\":\"PCS\"}";
    }

    private static String content(Long version, String... lines) {
        return "{\"baseQty\":1,\"baseUom\":\"PCS\",\"yieldPct\":100,\"changeNote\":\"n\"" + (version == null ? "" : ",\"version\":" + version)
                + ",\"lines\":[" + String.join(",", lines) + "]}";
    }

    private static String createBody(UUID item, String... lines) {
        return "{\"itemId\":\"" + item + "\",\"content\":" + content(null, lines) + "}";
    }

    private ResultActions createRaw(User u, String body) throws Exception {
        return mvc.perform(post("/api/v1/boms").header("Authorization", u.bearer()).contentType(MediaType.APPLICATION_JSON).content(body));
    }

    private UUID bomOf(UUID item) {
        return jdbc.queryForObject("select id from bom.bom where item_id = ?", UUID.class, item);
    }

    private UUID createBom(User u, UUID item, String... lines) throws Exception {
        createRaw(u, createBody(item, lines)).andExpect(status().isCreated()).andExpect(jsonPath("$.versionNo").value(1)).andExpect(jsonPath("$.status").value("DRAFT"));
        return bomOf(item);
    }

    private ResultActions act(User u, UUID bom, int no, String action, String json) throws Exception {
        var req = post("/api/v1/boms/" + bom + "/versions/" + no + "/" + action).header("Authorization", u.bearer());
        return json == null ? mvc.perform(req) : mvc.perform(req.contentType(MediaType.APPLICATION_JSON).content(json));
    }

    private UUID approved(UUID item, String... lines) throws Exception {
        UUID bom = createBom(author, item, lines);
        act(author, bom, 1, "submit", null).andExpect(status().isOk());
        act(approver, bom, 1, "approve", null).andExpect(status().isOk());
        return bom;
    }

    private String statusOf(UUID bom, int no) {
        return jdbc.queryForObject("select status from bom.bom_version where bom_id = ? and version_no = ?", String.class, bom, no);
    }

    // ---------------------------------------------------------------- create / validation
    @Test void createBuildsBomWithDraftVersionOne() throws Exception {
        UUID bom = createBom(author, fg, line(rm1, "2"), line(rm2, "0.5"));
        mvc.perform(get("/api/v1/boms/" + bom + "/versions/1").header("Authorization", viewer.bearer())).andExpect(status().isOk())
           .andExpect(jsonPath("$.lines", hasSize(2))).andExpect(jsonPath("$.lines[0].issueMethod").value("MANUAL"));
        mvc.perform(get("/api/v1/boms?q=" + "B").header("Authorization", viewer.bearer())).andExpect(status().isOk());
        assertThat(jdbc.queryForObject("select count(*) from audit.audit_log where action = 'BOM_CREATED' and entity_id = ?", Integer.class, bom)).isEqualTo(1);
    }

    @Test void secondBomForTheSameItemIs409() throws Exception {
        createBom(author, fg, line(rm1, "1"));
        createRaw(author, createBody(fg, line(rm1, "1"))).andExpect(status().isConflict());
    }

    @Test void invalidContentIs422() throws Exception {
        createRaw(author, createBody(rm1, line(rm2, "1"))).andExpect(status().isUnprocessableEntity()).andExpect(jsonPath("$.message", containsString("finished or semi-finished")));
        createRaw(author, createBody(fg, line(fg, "1"))).andExpect(status().isUnprocessableEntity()).andExpect(jsonPath("$.message", containsString("own component")));
        createRaw(author, createBody(fg, line(rm1, "1"), line(rm1, "2"))).andExpect(status().isUnprocessableEntity()).andExpect(jsonPath("$.message", containsString("twice")));
        createRaw(author, createBody(fg, line(inactive, "1"))).andExpect(status().isUnprocessableEntity()).andExpect(jsonPath("$.message", containsString("inactive")));
        createRaw(author, createBody(fg, line(byProduct, "1"))).andExpect(status().isUnprocessableEntity());
        createRaw(author, createBody(fg, line(rm1, "0"))).andExpect(status().isUnprocessableEntity());
        createRaw(author, createBody(fg, "{\"componentItemId\":\"" + rm1 + "\",\"qtyPerBase\":1,\"uom\":\"KG\"}")).andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.message", containsString("cannot be converted")));
        createRaw(author, "{\"itemId\":\"" + fg + "\",\"content\":" + content(null) + "}").andExpect(status().isBadRequest());
        assertThat(jdbc.queryForObject("select count(*) from bom.bom where item_id = ?", Integer.class, fg)).isZero();
    }

    @Test void permissionsAndScope() throws Exception {
        createRaw(viewer, createBody(fg, line(rm1, "1"))).andExpect(status().isForbidden());
        createRaw(factoryMgr, createBody(fg, line(rm1, "1"))).andExpect(status().isForbidden());
        mvc.perform(get("/api/v1/boms").header("Authorization", factoryMgr.bearer())).andExpect(status().isOk());
        mvc.perform(get("/api/v1/boms")).andExpect(status().isUnauthorized());
    }

    // ---------------------------------------------------------------- draft editing
    @Test void onlyTheAuthorEditsAndOnlyWhileDraftWithOptimisticLock() throws Exception {
        UUID bom = createBom(author, fg, line(rm1, "1"));
        String url = "/api/v1/boms/" + bom + "/versions/1";
        mvc.perform(put(url).header("Authorization", approver.bearer()).contentType(MediaType.APPLICATION_JSON).content(content(0L, line(rm1, "9")))).andExpect(status().isForbidden());
        mvc.perform(put(url).header("Authorization", author.bearer()).contentType(MediaType.APPLICATION_JSON).content(content(0L, line(rm1, "3"), line(rm2, "1"))))
           .andExpect(status().isOk()).andExpect(jsonPath("$.lines", hasSize(2))).andExpect(jsonPath("$.version").value(1));
        mvc.perform(put(url).header("Authorization", author.bearer()).contentType(MediaType.APPLICATION_JSON).content(content(0L, line(rm1, "4")))).andExpect(status().isConflict());
        act(author, bom, 1, "submit", null).andExpect(status().isOk()).andExpect(jsonPath("$.status").value("IN_REVIEW"));
        mvc.perform(put(url).header("Authorization", author.bearer()).contentType(MediaType.APPLICATION_JSON).content(content(2L, line(rm1, "4")))).andExpect(status().isConflict());
        act(approver, bom, 1, "submit", null).andExpect(status().isForbidden());
    }

    @Test void discardingTheOnlyDraftRemovesTheBom() throws Exception {
        UUID bom = createBom(author, fg, line(rm1, "1"));
        mvc.perform(delete("/api/v1/boms/" + bom + "/versions/1").header("Authorization", approver.bearer())).andExpect(status().isForbidden());
        mvc.perform(delete("/api/v1/boms/" + bom + "/versions/1").header("Authorization", author.bearer())).andExpect(status().isNoContent());
        assertThat(jdbc.queryForObject("select count(*) from bom.bom where id = ?", Integer.class, bom)).isZero();
    }

    // ---------------------------------------------------------------- approval
    @Test void submitThenApproveByAnotherPersonMakesItCurrent() throws Exception {
        UUID bom = createBom(author, fg, line(rm1, "2"));
        act(author, bom, 1, "submit", null).andExpect(status().isOk());
        act(author, bom, 1, "approve", null).andExpect(status().isForbidden());
        assertThat(statusOf(bom, 1)).isEqualTo("IN_REVIEW");
        act(approver, bom, 1, "approve", "{\"note\":\"ok\"}").andExpect(status().isOk()).andExpect(jsonPath("$.status").value("APPROVED"))
           .andExpect(jsonPath("$.approvedBy").value(approver.profileId().toString()));
        mvc.perform(get("/api/v1/boms/" + bom).header("Authorization", viewer.bearer())).andExpect(status().isOk())
           .andExpect(jsonPath("$.currentVersionNo").value(1)).andExpect(jsonPath("$.versions", hasSize(1)));
        act(approver, bom, 1, "approve", null).andExpect(status().isConflict());
        act(factoryMgr, bom, 1, "approve", null).andExpect(status().isForbidden());
    }

    @Test void rejectNeedsANoteAndSendsItBackToDraft() throws Exception {
        UUID bom = createBom(author, fg, line(rm1, "2"));
        act(author, bom, 1, "submit", null).andExpect(status().isOk());
        act(approver, bom, 1, "reject", "{\"note\":\"\"}").andExpect(status().isBadRequest());
        act(approver, bom, 1, "reject", "{\"note\":\"qty wrong\"}").andExpect(status().isOk()).andExpect(jsonPath("$.status").value("DRAFT"))
           .andExpect(jsonPath("$.decisionNote").value("qty wrong"));
        mvc.perform(put("/api/v1/boms/" + bom + "/versions/1").header("Authorization", author.bearer()).contentType(MediaType.APPLICATION_JSON)
                .content(content(2L, line(rm1, "3")))).andExpect(status().isOk());
    }

    @Test void approvedVersionsAreImmutableAndChangeMeansANewVersion() throws Exception {
        UUID bom = approved(fg, line(rm1, "2"));
        mvc.perform(put("/api/v1/boms/" + bom + "/versions/1").header("Authorization", author.bearer()).contentType(MediaType.APPLICATION_JSON)
                .content(content(3L, line(rm1, "9")))).andExpect(status().isConflict());
        mvc.perform(delete("/api/v1/boms/" + bom + "/versions/1").header("Authorization", author.bearer())).andExpect(status().isConflict());
        mvc.perform(post("/api/v1/boms/" + bom + "/versions").header("Authorization", author.bearer())).andExpect(status().isCreated())
           .andExpect(jsonPath("$.versionNo").value(2)).andExpect(jsonPath("$.status").value("DRAFT")).andExpect(jsonPath("$.lines", hasSize(1)));
        mvc.perform(post("/api/v1/boms/" + bom + "/versions").header("Authorization", author.bearer())).andExpect(status().isConflict());
        assertThat(statusOf(bom, 1)).isEqualTo("APPROVED");
    }

    @Test void approvingANewVersionSupersedesTheOldOne() throws Exception {
        UUID bom = approved(fg, line(rm1, "2"));
        mvc.perform(post("/api/v1/boms/" + bom + "/versions").header("Authorization", author.bearer())).andExpect(status().isCreated());
        mvc.perform(put("/api/v1/boms/" + bom + "/versions/2").header("Authorization", author.bearer()).contentType(MediaType.APPLICATION_JSON)
                .content(content(0L, line(rm1, "3"), line(rm2, "1")))).andExpect(status().isOk());
        act(author, bom, 2, "submit", null).andExpect(status().isOk());
        act(approver, bom, 2, "approve", null).andExpect(status().isOk());
        assertThat(statusOf(bom, 1)).isEqualTo("SUPERSEDED");
        assertThat(statusOf(bom, 2)).isEqualTo("APPROVED");
        mvc.perform(get("/api/v1/boms/" + bom).header("Authorization", viewer.bearer())).andExpect(jsonPath("$.currentVersionNo").value(2));
    }

    @Test void aComponentDeactivatedAfterSavingBlocksApproval() throws Exception {
        UUID bom = createBom(author, fg, line(rm1, "2"), line(rm2, "1"));
        act(author, bom, 1, "submit", null).andExpect(status().isOk());
        jdbc.update("update item.item set status = 'INACTIVE' where id = ?", rm2);
        act(approver, bom, 1, "approve", null).andExpect(status().isUnprocessableEntity()).andExpect(jsonPath("$.message", containsString("Line 2")));
        assertThat(statusOf(bom, 1)).isEqualTo("IN_REVIEW");
    }

    @Test void cyclesThroughApprovedBomsAreBlockedAtApproval() throws Exception {
        approved(semi, line(rm1, "1"));              // semi = rm1
        UUID fgBom = createBom(author, fg, line(semi, "1")); // fg = semi
        act(author, fgBom, 1, "submit", null).andExpect(status().isOk());
        act(approver, fgBom, 1, "approve", null).andExpect(status().isOk());
        // now try semi' = fg  => semi -> fg -> semi
        UUID semiBom = bomOf(semi);
        mvc.perform(post("/api/v1/boms/" + semiBom + "/versions").header("Authorization", author.bearer())).andExpect(status().isCreated());
        mvc.perform(put("/api/v1/boms/" + semiBom + "/versions/2").header("Authorization", author.bearer()).contentType(MediaType.APPLICATION_JSON)
                .content(content(0L, line(fg, "1")))).andExpect(status().isOk());
        act(author, semiBom, 2, "submit", null).andExpect(status().isOk());
        act(approver, semiBom, 2, "approve", null).andExpect(status().isUnprocessableEntity()).andExpect(jsonPath("$.message", containsString("Cycle")));
        assertThat(statusOf(semiBom, 1)).isEqualTo("APPROVED");
        assertThat(statusOf(semiBom, 2)).isEqualTo("IN_REVIEW");
    }

    @Test void concurrentApprovalsHaveOneWinner() throws Exception {
        UUID bom = createBom(author, fg, line(rm1, "2"));
        act(author, bom, 1, "submit", null).andExpect(status().isOk());
        User second = TestUsers.create(jdbc, "SUPER_ADMIN", "ORG", null);
        var pool = Executors.newFixedThreadPool(2);
        try {
            Callable<Integer> a = () -> act(approver, bom, 1, "approve", null).andReturn().getResponse().getStatus();
            Callable<Integer> b = () -> act(second, bom, 1, "approve", null).andReturn().getResponse().getStatus();
            List<Integer> codes = pool.invokeAll(List.of(a, b)).stream().map(f -> { try { return f.get(); } catch (Exception e) { throw new RuntimeException(e); } }).toList();
            assertThat(codes).containsExactlyInAnyOrder(200, 409);
        } finally {
            pool.shutdownNow();
        }
        assertThat(jdbc.queryForObject("select count(*) from bom.bom_version where bom_id = ? and status = 'APPROVED'", Integer.class, bom)).isEqualTo(1);
    }

    @Test void retireClearsTheCurrentVersion() throws Exception {
        UUID bom = approved(fg, line(rm1, "2"));
        act(author, bom, 1, "retire", null).andExpect(status().isOk()); // SUPER_ADMIN holds BOM_APPROVE too
        assertThat(statusOf(bom, 1)).isEqualTo("RETIRED");
        mvc.perform(get("/api/v1/boms/" + bom).header("Authorization", viewer.bearer())).andExpect(jsonPath("$.currentVersionId").doesNotExist());
        act(factoryMgr, bom, 1, "retire", null).andExpect(status().isForbidden());
    }

    // ---------------------------------------------------------------- diff
    @Test void diffReportsAddedRemovedAndChangedLines() throws Exception {
        UUID bom = approved(fg, line(rm1, "2"), line(rm2, "1"));
        mvc.perform(post("/api/v1/boms/" + bom + "/versions").header("Authorization", author.bearer())).andExpect(status().isCreated());
        mvc.perform(put("/api/v1/boms/" + bom + "/versions/2").header("Authorization", author.bearer()).contentType(MediaType.APPLICATION_JSON)
                .content(content(0L, line(rm1, "3"), line(rm3, "4")))).andExpect(status().isOk());
        mvc.perform(get("/api/v1/boms/" + bom + "/diff?from=1&to=2").header("Authorization", viewer.bearer())).andExpect(status().isOk())
           .andExpect(jsonPath("$.added", hasSize(1))).andExpect(jsonPath("$.added[0].componentItemId").value(rm3.toString()))
           .andExpect(jsonPath("$.removed", hasSize(1))).andExpect(jsonPath("$.removed[0].componentItemId").value(rm2.toString()))
           .andExpect(jsonPath("$.changed", hasSize(1))).andExpect(jsonPath("$.changed[0].before.qtyPerBase").value(2))
           .andExpect(jsonPath("$.changed[0].after.qtyPerBase").value(3)).andExpect(jsonPath("$.headerChanged").value(false));
        mvc.perform(get("/api/v1/boms/" + bom + "/diff?from=1&to=9").header("Authorization", viewer.bearer())).andExpect(status().isNotFound());
    }
}

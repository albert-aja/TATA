package com.pms.notification;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.hasItem;
import static org.hamcrest.Matchers.hasSize;
import static org.hamcrest.Matchers.not;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.pms.platform.events.ApprovalRequestedEvent;
import com.pms.platform.events.LotExpiredEvent;
import com.pms.platform.events.LotExpiringEvent;
import com.pms.platform.events.LowStockDetectedEvent;
import com.pms.platform.events.WorkOrderHeldEvent;
import com.pms.support.PostgresIT;
import com.pms.support.TestDecoderConfig;
import com.pms.support.TestUsers;
import com.pms.support.TestUsers.User;
import java.math.BigDecimal;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

@AutoConfigureMockMvc
@Import(TestDecoderConfig.class)
class NotificationApiIT extends PostgresIT {

    @Autowired MockMvc mvc;
    @Autowired JdbcTemplate jdbc;
    @Autowired ApplicationEventPublisher events;

    private static final ObjectMapper JSON = new ObjectMapper();

    UUID fa, fb, itemId;
    User adminOrg, mgrA, mgrA2, mgrB, viewerA;

    @BeforeEach
    void fixture() {
        String tag = UUID.randomUUID().toString().substring(0, 8).toUpperCase();
        UUID org = UUID.randomUUID(), le = UUID.randomUUID();
        jdbc.update("insert into org.organization(id, code, name) values (?, ?, 'O')", org, "ONT" + tag);
        jdbc.update("insert into org.legal_entity(id, organization_id, code, name) values (?, ?, ?, 'LE')", le, org, "LNT" + tag);
        fa = UUID.randomUUID();
        fb = UUID.randomUUID();
        jdbc.update("insert into org.factory(id, organization_id, legal_entity_id, code, name) values (?, ?, ?, ?, 'FA')", fa, org, le, "FA" + tag);
        jdbc.update("insert into org.factory(id, organization_id, legal_entity_id, code, name) values (?, ?, ?, ?, 'FB')", fb, org, le, "FB" + tag);

        itemId = UUID.randomUUID();
        jdbc.update("insert into item.item(id, code, name, kind, base_uom) values (?, ?, 'Steel Sheet', 'RAW_MATERIAL', 'PCS')",
                itemId, "RM-" + tag);

        adminOrg = TestUsers.create(jdbc, "SUPER_ADMIN", "ORG", null);
        mgrA = TestUsers.create(jdbc, "FACTORY_MANAGER", "FACTORY", fa);
        mgrA2 = TestUsers.create(jdbc, "FACTORY_MANAGER", "FACTORY", fa);
        mgrB = TestUsers.create(jdbc, "FACTORY_MANAGER", "FACTORY", fb);
        viewerA = TestUsers.create(jdbc, "VIEWER", "FACTORY", fa);
    }

    @Test
    void notificationsCoverAllSourcesScopeDedupPaginationReadAndRevocation() throws Exception {
        UUID sigId = UUID.randomUUID(), lot1 = UUID.randomUUID(), lot2 = UUID.randomUUID(), woId = UUID.randomUUID();

        // Low stock, expiring, expired (factory A)
        events.publishEvent(new LowStockDetectedEvent(sigId, fa, itemId, "RM-01", "Steel Sheet", "PCS", BigDecimal.valueOf(5), BigDecimal.TEN, BigDecimal.valueOf(15)));
        // Repeat unread same dedup key -> deduplicated
        events.publishEvent(new LowStockDetectedEvent(sigId, fa, itemId, "RM-01", "Steel Sheet", "PCS", BigDecimal.valueOf(5), BigDecimal.TEN, BigDecimal.valueOf(15)));

        events.publishEvent(new LotExpiringEvent(lot1, fa, itemId, "RM-01", "LOT-1", Instant.now().plus(2, ChronoUnit.DAYS)));
        events.publishEvent(new LotExpiredEvent(lot2, fa, itemId, "RM-01", "LOT-2", Instant.now().minus(1, ChronoUnit.DAYS)));

        // Work order on hold by mgrA -> mgrA2 & viewerA & adminOrg receive, actor mgrA excluded
        events.publishEvent(new WorkOrderHeldEvent(woId, "WO-HOLD-1", fa, "FG-01", "Machine down", mgrA.profileId()));

        // Waiting approvals: PO in FA submitted by mgrA -> mgrA2 & adminOrg receive, submitter mgrA & viewerA excluded
        UUID poId = UUID.randomUUID();
        events.publishEvent(new ApprovalRequestedEvent("PURCHASE_ORDER", poId, "PO-001", fa, "PROC_APPROVE", mgrA.profileId()));

        // Org-wide BOM waiting approval submitted by mgrA -> adminOrg receives, factory managers do not
        UUID bomVerId = UUID.randomUUID();
        events.publishEvent(new ApprovalRequestedEvent("BOM_VERSION", bomVerId, "BOM v1", null, "BOM_APPROVE", mgrA.profileId()));

        // Manager in FB sees zero FA notifications
        mvc.perform(get("/api/v1/notifications").header("Authorization", mgrB.bearer()))
                .andExpect(status().isOk())
                .andExpect(header().string("X-Total-Count", "0"))
                .andExpect(jsonPath("$", hasSize(0)));

        // Viewer in FA sees LOW_STOCK, LOT_EXPIRING, LOT_EXPIRED, WO_ON_HOLD (4), not APPROVAL_WAITING
        mvc.perform(get("/api/v1/notifications").header("Authorization", viewerA.bearer()))
                .andExpect(status().isOk())
                .andExpect(header().string("X-Total-Count", "4"))
                .andExpect(jsonPath("$[*].type", hasItem("LOW_STOCK")))
                .andExpect(jsonPath("$[*].type", not(hasItem("APPROVAL_WAITING"))));

        // mgrA2 in FA sees LOW_STOCK, LOT_EXPIRING, LOT_EXPIRED, WO_ON_HOLD, APPROVAL_WAITING (5)
        MvcResult listRes = mvc.perform(get("/api/v1/notifications").param("page", "0").param("size", "2").header("Authorization", mgrA2.bearer()))
                .andExpect(status().isOk())
                .andExpect(header().string("X-Total-Count", "5"))
                .andExpect(jsonPath("$", hasSize(2)))
                .andReturn();
        String firstId = JSON.readTree(listRes.getResponse().getContentAsString()).get(0).get("id").asText();

        mvc.perform(get("/api/v1/notifications/unread-count").header("Authorization", mgrA2.bearer()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.count").value(5));

        // Cross-user read returns 404
        mvc.perform(post("/api/v1/notifications/" + firstId + "/read").header("Authorization", mgrB.bearer()))
                .andExpect(status().isNotFound());

        // Mark one read -> unread count drops to 4
        mvc.perform(post("/api/v1/notifications/" + firstId + "/read").header("Authorization", mgrA2.bearer()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.readAt").isNotEmpty());
        mvc.perform(get("/api/v1/notifications/unread-count").header("Authorization", mgrA2.bearer()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.count").value(4));

        // Admin sees org-wide BOM approval waiting as well
        mvc.perform(get("/api/v1/notifications").header("Authorization", adminOrg.bearer()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[*].entityType", hasItem("BOM_VERSION")));

        // Mark all read -> unread count 0
        mvc.perform(post("/api/v1/notifications/read-all").header("Authorization", mgrA2.bearer()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.markedRead").value(4));
        mvc.perform(get("/api/v1/notifications/unread-count").header("Authorization", mgrA2.bearer()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.count").value(0));

        // Revoking FA grant while user still holds VIEWER on another factory hides FA notifications immediately
        UUID fc = UUID.randomUUID();
        jdbc.update("insert into org.factory(id, organization_id, legal_entity_id, code, name) select ?, organization_id, legal_entity_id, ?, 'FC' from org.factory where id = ?",
                fc, "FC" + UUID.randomUUID().toString().substring(0, 6), fa);
        jdbc.update("""
                insert into iam.staff_scope_grant(staff_profile_id, role_id, scope_type, scope_id)
                select ?, r.id, 'FACTORY', ? from iam.role r where r.code = 'VIEWER'""", mgrA2.profileId(), fc);
        jdbc.update("update iam.staff_scope_grant set revoked_at = now() where staff_profile_id = ? and scope_id = ?", mgrA2.profileId(), fa);
        mvc.perform(get("/api/v1/notifications").header("Authorization", mgrA2.bearer()))
                .andExpect(status().isOk())
                .andExpect(header().string("X-Total-Count", "0"));

        // Confirm zero rows written to integ.outbox_event (remains dormant until Phase 6)
        assertThat(jdbc.queryForObject("select count(*) from integ.outbox_event", Integer.class)).isZero();
    }

    @Test
    void holdingWorkOrderTriggersNotificationEndToEnd() throws Exception {
        UUID itemFg = UUID.randomUUID(), woId = UUID.randomUUID();
        jdbc.update("insert into item.item(id, code, name, kind, base_uom) values (?, ?, 'Chair', 'FINISHED_GOOD', 'PCS')",
                itemFg, "CHAIR-" + UUID.randomUUID().toString().substring(0, 6));
        jdbc.update("""
                insert into wo.work_order(id, no, factory_id, item_id, item_code, item_name, planned_qty, uom, planned_base_qty, status)
                values (?, ?, ?, ?, 'CHAIR', 'Chair', 5, 'PCS', 5, 'RELEASED')""",
                woId, "WO-N-" + UUID.randomUUID().toString().substring(0, 6), fa, itemFg);

        mvc.perform(post("/api/v1/work-orders/" + woId + "/hold").header("Authorization", mgrA.bearer())
                .contentType(MediaType.APPLICATION_JSON).content("{\"reason\":\"Power issue\"}"))
                .andExpect(status().isOk());

        mvc.perform(get("/api/v1/notifications").header("Authorization", viewerA.bearer()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[*].type", hasItem("WO_ON_HOLD")));
    }
}

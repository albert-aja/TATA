package com.pms.wo;

import static org.hamcrest.Matchers.hasItem;
import static org.hamcrest.Matchers.hasSize;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.pms.support.PostgresIT;
import com.pms.support.TestDecoderConfig;
import com.pms.support.TestUsers;
import com.pms.support.TestUsers.User;
import java.sql.Date;
import java.sql.Time;
import java.time.LocalDate;
import java.time.LocalTime;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;

@AutoConfigureMockMvc
@Import(TestDecoderConfig.class)
class StationApiIT extends PostgresIT {

    @Autowired MockMvc mvc;
    @Autowired JdbcTemplate jdbc;

    UUID fa, fb, wsA, wsB, woA, shiftId;
    User viewerA, mgrB, dtOnlyA, woOnlyA;

    @BeforeEach
    void fixture() {
        String tag = UUID.randomUUID().toString().substring(0, 8).toUpperCase();
        UUID org = UUID.randomUUID(), le = UUID.randomUUID();
        jdbc.update("insert into org.organization(id, code, name) values (?, ?, 'O')", org, "OST" + tag);
        jdbc.update("insert into org.legal_entity(id, organization_id, code, name) values (?, ?, ?, 'LE')", le, org, "LST" + tag);
        fa = UUID.randomUUID();
        fb = UUID.randomUUID();
        jdbc.update("insert into org.factory(id, organization_id, legal_entity_id, code, name) values (?, ?, ?, ?, 'FA')", fa, org, le, "FA" + tag);
        jdbc.update("insert into org.factory(id, organization_id, legal_entity_id, code, name) values (?, ?, ?, ?, 'FB')", fb, org, le, "FB" + tag);
        wsA = UUID.randomUUID();
        wsB = UUID.randomUUID();
        jdbc.update("insert into org.workstation(id, factory_id, code, name, type) values (?, ?, ?, 'Assembly 1', 'LINE')", wsA, fa, "WSA-" + tag);
        jdbc.update("insert into org.workstation(id, factory_id, code, name, type) values (?, ?, ?, 'Assembly 2', 'LINE')", wsB, fb, "WSB-" + tag);

        shiftId = UUID.randomUUID();
        jdbc.update("insert into org.shift(id, factory_id, code, name, start_time, end_time, break_minutes, crosses_midnight) values (?, ?, 'ALLDAY', 'All Day', ?, ?, 0, false)",
                shiftId, fa, Time.valueOf(LocalTime.of(0, 0)), Time.valueOf(LocalTime.of(23, 59)));
        jdbc.update("insert into org.workstation_shift(workstation_id, shift_id, effective_from) values (?, ?, ?)",
                wsA, shiftId, Date.valueOf(LocalDate.of(2020, 1, 1)));

        UUID itemId = UUID.randomUUID();
        jdbc.update("insert into item.item(id, code, name, kind, base_uom) values (?, ?, 'Widget', 'FINISHED_GOOD', 'PCS')", itemId, "FG-" + tag);

        woA = UUID.randomUUID();
        jdbc.update("""
                insert into wo.work_order(id, no, factory_id, item_id, item_code, item_name, planned_qty, uom, planned_base_qty, status, completed_base_qty)
                values (?, ?, ?, ?, ?, 'Widget', 20, 'PCS', 20, 'IN_PROGRESS', 5)""",
                woA, "WO-ST-" + tag, fa, itemId, "FG-" + tag);
        jdbc.update("""
                insert into wo.wo_operation(wo_id, seq, name, workstation_type, workstation_id, workstation_code, planned_minutes)
                values (?, 10, 'Assemble', 'LINE', ?, ?, 60)""", woA, wsA, "WSA-" + tag);

        UUID reqId = UUID.randomUUID();
        jdbc.update("insert into wo.wo_material_requirement(id, wo_id, line_no, component_item_id, component_code, component_name, required_qty, uom, issue_method) values (?, ?, 1, ?, 'COMP', 'Comp', 20, 'PCS', 'MANUAL')",
                reqId, woA, itemId);
        jdbc.update("""
                insert into wo.wo_movement(wo_id, kind, batch_id, line_idx, doc_no, requirement_id, item_id, item_code, qty, uom, qty_base, reason_code)
                values (?, 'SCRAP', ?, 1, 'SCR-1', ?, ?, 'COMP', 2, 'PCS', 2, 'DMG')""",
                woA, UUID.randomUUID(), reqId, itemId);

        UUID catId = jdbc.queryForObject("select id from wo.downtime_category where code = 'MECH'", UUID.class);
        jdbc.update("""
                insert into wo.downtime_event(factory_id, workstation_id, workstation_code, wo_id, shift_id, category_id, category_code, planned, reason, started_at, recorded_by)
                values (?, ?, ?, ?, ?, ?, 'MECH', false, 'Sensor check', now(), ?)""",
                fa, wsA, "WSA-" + tag, woA, shiftId, catId, UUID.randomUUID());

        viewerA = TestUsers.create(jdbc, "VIEWER", "FACTORY", fa);
        mgrB = TestUsers.create(jdbc, "FACTORY_MANAGER", "FACTORY", fb);

        UUID dtRole = UUID.randomUUID(), woRole = UUID.randomUUID();
        jdbc.update("insert into iam.role(id, code, name) values (?, ?, 'DT Only')", dtRole, "DTO_" + tag);
        jdbc.update("insert into iam.role_permission(role_id, permission_code) values (?, 'DOWNTIME_VIEW')", dtRole);
        dtOnlyA = TestUsers.create(jdbc, "DTO_" + tag, "FACTORY", fa);

        jdbc.update("insert into iam.role(id, code, name) values (?, ?, 'WO Only')", woRole, "WOO_" + tag);
        jdbc.update("insert into iam.role_permission(role_id, permission_code) values (?, 'WO_VIEW')", woRole);
        woOnlyA = TestUsers.create(jdbc, "WOO_" + tag, "FACTORY", fa);
    }

    @Test
    void stationPayloadRespectsFactoryScopeAndModulePermissions() throws Exception {
        // Cross-factory -> 404
        mvc.perform(get("/api/v1/workstations/" + wsA + "/station").header("Authorization", mgrB.bearer()))
                .andExpect(status().isNotFound());

        // Viewer in FA sees work order, scrap total, current shift, open downtime, and categories
        mvc.perform(get("/api/v1/workstations/" + wsA + "/station").header("Authorization", viewerA.bearer()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.workstation.id").value(wsA.toString()))
                .andExpect(jsonPath("$.currentShift.code").value("ALLDAY"))
                .andExpect(jsonPath("$.workOrders", hasSize(1)))
                .andExpect(jsonPath("$.workOrders[0].completedBaseQty").value(5))
                .andExpect(jsonPath("$.workOrders[0].scrapQty").value(2))
                .andExpect(jsonPath("$.openDowntime.categoryCode").value("MECH"))
                .andExpect(jsonPath("$.downtimeCategories[*].code", hasItem("MECH")));

        // User with only DOWNTIME_VIEW gets openDowntime + categories, empty workOrders
        mvc.perform(get("/api/v1/workstations/" + wsA + "/station").header("Authorization", dtOnlyA.bearer()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.workOrders", hasSize(0)))
                .andExpect(jsonPath("$.openDowntime.categoryCode").value("MECH"));

        // User with only WO_VIEW gets workOrders, null openDowntime, empty categories
        mvc.perform(get("/api/v1/workstations/" + wsA + "/station").header("Authorization", woOnlyA.bearer()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.workOrders", hasSize(1)))
                .andExpect(jsonPath("$.openDowntime").doesNotExist())
                .andExpect(jsonPath("$.downtimeCategories", hasSize(0)));
    }
}

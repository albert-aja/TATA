package com.pms.wo;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.pms.support.PostgresIT;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;

class WorkOrderSchemaIT extends PostgresIT {

    @Autowired JdbcTemplate jdbc;

    UUID wo;

    @BeforeEach
    void fixture() {
        wo = UUID.randomUUID();
        jdbc.update("insert into wo.work_order(id, no, factory_id, item_id, item_code, item_name, planned_qty, uom, planned_base_qty) values (?, ?, ?, ?, 'I', 'I', 5, 'PCS', 5)",
                wo, "WO-" + wo, UUID.randomUUID(), UUID.randomUUID());
    }

    private List<String> perms(String role) {
        return jdbc.queryForList("select permission_code from iam.role_permission rp join iam.role r on r.id = rp.role_id where r.code = ? and permission_code like 'WO_%'", String.class, role);
    }

    @Test
    void permissionsAreSeededForTheRightRoles() {
        assertThat(perms("SUPER_ADMIN")).containsExactlyInAnyOrder("WO_VIEW", "WO_MANAGE", "WO_RELEASE", "WO_EXECUTE");
        assertThat(perms("FACTORY_MANAGER")).containsExactlyInAnyOrder("WO_VIEW", "WO_MANAGE", "WO_RELEASE", "WO_EXECUTE");
        assertThat(perms("VIEWER")).containsExactly("WO_VIEW");
    }

    @Test
    void invalidValuesAreRejected() {
        assertThatThrownBy(() -> jdbc.update("update wo.work_order set planned_qty = 0 where id = ?", wo)).isInstanceOf(Exception.class);
        assertThatThrownBy(() -> jdbc.update("update wo.work_order set status = 'BOGUS' where id = ?", wo)).isInstanceOf(Exception.class);
        assertThatThrownBy(() -> jdbc.update("update wo.work_order set priority = 10 where id = ?", wo)).isInstanceOf(Exception.class);
        assertThatThrownBy(() -> jdbc.update("update wo.work_order set planned_start = '2026-12-20', planned_end = '2026-12-10' where id = ?", wo)).isInstanceOf(Exception.class);
        assertThatThrownBy(() -> jdbc.update("insert into wo.work_order(no, factory_id, item_id, item_code, item_name, planned_qty, uom, planned_base_qty) values (?, ?, ?, 'I', 'I', 1, 'PCS', 1)",
                "WO-" + wo, UUID.randomUUID(), UUID.randomUUID())).as("duplicate number").isInstanceOf(Exception.class);
    }

    @Test
    void childRowsAreUniquePerWorkOrder() {
        UUID comp = UUID.randomUUID();
        jdbc.update("insert into wo.wo_material_requirement(wo_id, line_no, component_item_id, component_code, component_name, required_qty, uom, issue_method) values (?, 1, ?, 'C', 'C', 1, 'PCS', 'MANUAL')", wo, comp);
        assertThatThrownBy(() -> jdbc.update("insert into wo.wo_material_requirement(wo_id, line_no, component_item_id, component_code, component_name, required_qty, uom, issue_method) values (?, 1, ?, 'C', 'C', 1, 'PCS', 'MANUAL')", wo, comp)).isInstanceOf(Exception.class);
        assertThatThrownBy(() -> jdbc.update("update wo.wo_material_requirement set required_qty = 0 where wo_id = ?", wo)).isInstanceOf(Exception.class);
        jdbc.update("insert into wo.wo_operation(wo_id, seq, name, workstation_type, planned_minutes) values (?, 10, 'Cut', 'CUTTING', 5)", wo);
        assertThatThrownBy(() -> jdbc.update("insert into wo.wo_operation(wo_id, seq, name, workstation_type, planned_minutes) values (?, 10, 'Dup', 'X', 5)", wo)).isInstanceOf(Exception.class);
    }
}

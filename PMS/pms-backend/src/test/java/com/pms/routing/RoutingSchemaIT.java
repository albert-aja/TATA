package com.pms.routing;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.pms.support.PostgresIT;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;

class RoutingSchemaIT extends PostgresIT {

    @Autowired JdbcTemplate jdbc;

    UUID routing, version, operation;

    @BeforeEach
    void fixture() {
        UUID fg = UUID.randomUUID();
        jdbc.update("insert into item.item(id, code, name, kind, base_uom) values (?, ?, 'T', 'FINISHED_GOOD', 'PCS')", fg, "R" + fg.toString().substring(0, 8));
        routing = UUID.randomUUID();
        version = UUID.randomUUID();
        operation = UUID.randomUUID();
        jdbc.update("insert into rtg.routing(id, item_id) values (?, ?)", routing, fg);
        jdbc.update("insert into rtg.routing_version(id, routing_id, version_no) values (?, ?, 1)", version, routing);
        jdbc.update("insert into rtg.routing_operation(id, routing_version_id, seq, name, workstation_type) values (?, ?, 10, 'Cut', 'CUTTING')", operation, version);
    }

    private List<String> perms(String role) {
        return jdbc.queryForList("select permission_code from iam.role_permission rp join iam.role r on r.id = rp.role_id where r.code = ? and permission_code like 'ROUTING_%'", String.class, role);
    }

    @Test
    void permissionsAreSeededForTheRightRoles() {
        assertThat(perms("SUPER_ADMIN")).containsExactlyInAnyOrder("ROUTING_VIEW", "ROUTING_MANAGE", "ROUTING_APPROVE", "ROUTING_ASSIGN");
        assertThat(perms("FACTORY_MANAGER")).containsExactlyInAnyOrder("ROUTING_VIEW", "ROUTING_ASSIGN");
        assertThat(perms("VIEWER")).containsExactly("ROUTING_VIEW");
    }

    @Test
    void oneRoutingPerItemOneOpenVersionAndUniqueSeq() {
        UUID item = jdbc.queryForObject("select item_id from rtg.routing where id = ?", UUID.class, routing);
        assertThatThrownBy(() -> jdbc.update("insert into rtg.routing(item_id) values (?)", item)).isInstanceOf(Exception.class);
        assertThatThrownBy(() -> jdbc.update("insert into rtg.routing_version(routing_id, version_no) values (?, 2)", routing)).isInstanceOf(Exception.class);
        assertThatThrownBy(() -> jdbc.update("insert into rtg.routing_operation(routing_version_id, seq, name, workstation_type) values (?, 10, 'Dup', 'X')", version)).isInstanceOf(Exception.class);
        assertThatThrownBy(() -> jdbc.update("update rtg.routing_operation set setup_min = -1 where id = ?", operation)).isInstanceOf(Exception.class);
    }

    @Test
    void approvedOperationsAreFrozenButAssignmentsStayEditable() {
        jdbc.update("update rtg.routing_operation set name = 'Cut v2' where id = ?", operation);
        jdbc.update("update rtg.routing_version set status = 'APPROVED' where id = ?", version);
        assertThatThrownBy(() -> jdbc.update("update rtg.routing_operation set name = 'x' where id = ?", operation)).hasMessageContaining("cannot be changed");
        assertThatThrownBy(() -> jdbc.update("delete from rtg.routing_operation where id = ?", operation)).hasMessageContaining("cannot be changed");
        assertThatThrownBy(() -> jdbc.update("insert into rtg.routing_operation(routing_version_id, seq, name, workstation_type) values (?, 20, 'N', 'X')", version)).hasMessageContaining("cannot be changed");
        assertThatThrownBy(() -> jdbc.update("update rtg.routing_version set change_note = 'x' where id = ?", version)).hasMessageContaining("cannot be changed");
        assertThatThrownBy(() -> jdbc.update("update rtg.routing_version set status = 'DRAFT' where id = ?", version)).hasMessageContaining("cannot be changed");
        UUID factory = UUID.randomUUID(), ws = UUID.randomUUID();
        jdbc.update("insert into rtg.operation_assignment(routing_operation_id, factory_id, workstation_id) values (?, ?, ?)", operation, factory, ws);
        jdbc.update("update rtg.operation_assignment set workstation_id = ? where routing_operation_id = ?", UUID.randomUUID(), operation);
        assertThatThrownBy(() -> jdbc.update("insert into rtg.operation_assignment(routing_operation_id, factory_id, workstation_id) values (?, ?, ?)", operation, factory, ws)).isInstanceOf(Exception.class);
    }
}

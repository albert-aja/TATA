package com.pms.bom;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.pms.support.PostgresIT;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;

class BomSchemaIT extends PostgresIT {

    @Autowired JdbcTemplate jdbc;

    UUID fg, rm, bom, version;

    @BeforeEach
    void fixture() {
        fg = item("FINISHED_GOOD");
        rm = item("RAW_MATERIAL");
        bom = UUID.randomUUID();
        version = UUID.randomUUID();
        jdbc.update("insert into bom.bom(id, item_id) values (?, ?)", bom, fg);
        jdbc.update("insert into bom.bom_version(id, bom_id, version_no, base_qty, base_uom) values (?, ?, 1, 1, 'PCS')", version, bom);
        line(version, rm);
    }

    private UUID item(String kind) {
        UUID id = UUID.randomUUID();
        jdbc.update("insert into item.item(id, code, name, kind, base_uom) values (?, ?, 'T', ?, 'PCS')", id, "B" + id.toString().substring(0, 8), kind);
        return id;
    }

    private void line(UUID v, UUID component) {
        jdbc.update("insert into bom.bom_line(bom_version_id, line_no, component_item_id, qty_per_base, uom) values (?, 1, ?, 2, 'PCS')", v, component);
    }

    @Test
    void permissionsAreSeededForTheRightRoles() {
        List<String> admin = jdbc.queryForList("select permission_code from iam.role_permission rp join iam.role r on r.id = rp.role_id where r.code = 'SUPER_ADMIN' and permission_code like 'BOM_%'", String.class);
        List<String> manager = jdbc.queryForList("select permission_code from iam.role_permission rp join iam.role r on r.id = rp.role_id where r.code = 'FACTORY_MANAGER' and permission_code like 'BOM_%'", String.class);
        List<String> viewer = jdbc.queryForList("select permission_code from iam.role_permission rp join iam.role r on r.id = rp.role_id where r.code = 'VIEWER' and permission_code like 'BOM_%'", String.class);
        assertThat(admin).containsExactlyInAnyOrder("BOM_VIEW", "BOM_MANAGE", "BOM_APPROVE");
        assertThat(manager).containsExactly("BOM_VIEW");
        assertThat(viewer).containsExactly("BOM_VIEW");
    }

    @Test
    void oneBomPerItemAndOneOpenVersion() {
        assertThatThrownBy(() -> jdbc.update("insert into bom.bom(item_id) values (?)", fg)).isInstanceOf(Exception.class);
        assertThatThrownBy(() -> jdbc.update("insert into bom.bom_version(bom_id, version_no, base_qty, base_uom) values (?, 2, 1, 'PCS')", bom))
                .as("second open version").isInstanceOf(Exception.class);
    }

    @Test
    void draftIsEditableButApprovedIsFrozen() {
        jdbc.update("update bom.bom_line set qty_per_base = 3 where bom_version_id = ?", version);
        jdbc.update("update bom.bom_version set status = 'APPROVED' where id = ?", version);
        assertThatThrownBy(() -> jdbc.update("update bom.bom_line set qty_per_base = 9 where bom_version_id = ?", version)).hasMessageContaining("cannot be changed");
        assertThatThrownBy(() -> jdbc.update("delete from bom.bom_line where bom_version_id = ?", version)).hasMessageContaining("cannot be changed");
        assertThatThrownBy(() -> jdbc.update("insert into bom.bom_line(bom_version_id, line_no, component_item_id, qty_per_base, uom) values (?, 2, ?, 1, 'PCS')", version, item("RAW_MATERIAL")))
                .hasMessageContaining("cannot be changed");
        assertThatThrownBy(() -> jdbc.update("update bom.bom_version set base_qty = 5 where id = ?", version)).hasMessageContaining("cannot be changed");
        assertThatThrownBy(() -> jdbc.update("update bom.bom_version set status = 'DRAFT' where id = ?", version)).hasMessageContaining("cannot be changed");
        assertThatThrownBy(() -> jdbc.update("delete from bom.bom_version where id = ?", version)).hasMessageContaining("DRAFT");
        jdbc.update("update bom.bom_version set status = 'SUPERSEDED' where id = ?", version);
        jdbc.update("update bom.bom_version set status = 'RETIRED' where id = ?", version);
    }

    @Test
    void invalidValuesAreRejected() {
        assertThatThrownBy(() -> jdbc.update("update bom.bom_line set qty_per_base = 0 where bom_version_id = ?", version)).isInstanceOf(Exception.class);
        assertThatThrownBy(() -> jdbc.update("update bom.bom_line set scrap_pct = 100 where bom_version_id = ?", version)).isInstanceOf(Exception.class);
        assertThatThrownBy(() -> jdbc.update("update bom.bom_version set status = 'BOGUS' where id = ?", version)).isInstanceOf(Exception.class);
    }
}

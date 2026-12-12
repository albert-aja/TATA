package com.pms.infrastructure;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.pms.support.PostgresIT;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.DataAccessException;
import org.springframework.jdbc.core.JdbcTemplate;

class PalletSchemaIT extends PostgresIT {

    @Autowired JdbcTemplate jdbc;
    UUID item, factory, warehouse, pallet;

    @BeforeEach
    void fixture() {
        item = UUID.randomUUID();
        factory = UUID.randomUUID();
        warehouse = UUID.randomUUID();
        pallet = UUID.randomUUID();
        jdbc.update("insert into item.item(id, code, name, kind, base_uom) values (?, ?, 'P item', 'RAW_MATERIAL', 'KG')", item, "PL" + item.toString().substring(0, 8).toUpperCase());
        jdbc.update("insert into inv.pallet(id, code, factory_id, warehouse_id) values (?, ?, ?, ?)", pallet, code(), factory, warehouse);
    }

    private String code() { return String.format("%018d", Math.abs(UUID.randomUUID().getMostSignificantBits() % 1_000_000_000_000_000_000L)); }

    private void content(String qty, String cls) {
        jdbc.update("insert into inv.pallet_content(id, pallet_id, item_id, inventory_class, qty) values (?, ?, ?, ?, ?::numeric)", UUID.randomUUID(), pallet, item, cls, qty);
    }

    private UUID task(String status) {
        UUID id = UUID.randomUUID();
        jdbc.update("insert into inv.putaway_task(id, no, factory_id, warehouse_id, pallet_id, to_bin_id, status) values (?, ?, ?, ?, ?, ?, ?)", id, "PUT-" + id, factory, warehouse, pallet, UUID.randomUUID(), status);
        return id;
    }

    @Test void palletCodeIsUniqueAndStatusConstrained() {
        String existing = jdbc.queryForObject("select code from inv.pallet where id = ?", String.class, pallet);
        assertThatThrownBy(() -> jdbc.update("insert into inv.pallet(id, code, factory_id, warehouse_id) values (?, ?, ?, ?)", UUID.randomUUID(), existing, factory, warehouse)).isInstanceOf(DataAccessException.class);
        assertThatThrownBy(() -> jdbc.update("update inv.pallet set status = 'BOGUS' where id = ?", pallet)).isInstanceOf(DataAccessException.class);
    }

    @Test void contentNeedsPositiveQuantityAndIsUniquePerKey() {
        content("5", "RAW");
        assertThatThrownBy(() -> content("0", "FG")).isInstanceOf(DataAccessException.class);
        assertThatThrownBy(() -> content("-1", "FG")).isInstanceOf(DataAccessException.class);
        assertThatThrownBy(() -> content("5", "RAW")).isInstanceOf(DataAccessException.class);
        content("5", "FG");
    }

    @Test void onlyOneOpenPutawayTaskPerPallet() {
        task("OPEN");
        assertThatThrownBy(() -> task("OPEN")).isInstanceOf(DataAccessException.class);
        task("DONE");
        task("CANCELLED");
        assertThatThrownBy(() -> task("BOGUS")).isInstanceOf(DataAccessException.class);
    }

    @Test void labelCopiesAreBounded() {
        String sql = "insert into inv.label_print_log(id, pallet_id, copies, format) values (?, ?, ?, 'SSCC')";
        jdbc.update(sql, UUID.randomUUID(), pallet, 1);
        assertThatThrownBy(() -> jdbc.update(sql, UUID.randomUUID(), pallet, 0)).isInstanceOf(DataAccessException.class);
        assertThatThrownBy(() -> jdbc.update(sql, UUID.randomUUID(), pallet, 21)).isInstanceOf(DataAccessException.class);
    }

    private List<String> grants(String role) {
        return jdbc.queryForList("select rp.permission_code from iam.role_permission rp join iam.role r on r.id = rp.role_id where r.code = ? and rp.permission_code in ('INV_PALLET','INV_PUTAWAY') order by 1", String.class, role);
    }

    @Test void permissionsAreSeeded() {
        assertThat(grants("SUPER_ADMIN")).containsExactly("INV_PALLET", "INV_PUTAWAY");
        assertThat(grants("FACTORY_MANAGER")).containsExactly("INV_PALLET", "INV_PUTAWAY");
        assertThat(grants("VIEWER")).isEmpty();
    }
}

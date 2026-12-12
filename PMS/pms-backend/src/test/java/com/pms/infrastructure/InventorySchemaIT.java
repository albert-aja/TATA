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

class InventorySchemaIT extends PostgresIT {

    @Autowired JdbcTemplate jdbc;
    UUID item, factory, warehouse;

    @BeforeEach
    void fixture() {
        item = UUID.randomUUID();
        factory = UUID.randomUUID();
        warehouse = UUID.randomUUID();
        jdbc.update("insert into item.item(id, code, name, kind, base_uom) values (?, ?, 'Inv item', 'RAW_MATERIAL', 'KG')", item, "INV" + item.toString().substring(0, 8).toUpperCase());
    }

    private UUID ledger(String docType, UUID docId, String line, String kind, String qty) {
        UUID id = UUID.randomUUID();
        jdbc.update("""
                insert into inv.stock_ledger(id, factory_id, warehouse_id, item_id, inventory_class, movement_kind, qty_delta, uom, qty_delta_base,
                    source_doc_type, source_doc_id, source_line_id)
                values (?, ?, ?, ?, 'RAW', ?, ?::numeric, 'KG', ?::numeric, ?, ?, ?)""",
                id, factory, warehouse, item, kind, qty, qty, docType, docId, line);
        return id;
    }

    @Test void ledgerIsAppendOnly() {
        UUID id = ledger("TEST", UUID.randomUUID(), "1", "ADJUST_IN", "5");
        assertThatThrownBy(() -> jdbc.update("update inv.stock_ledger set qty_delta = 6, qty_delta_base = 6 where id = ?", id)).isInstanceOf(DataAccessException.class);
        assertThatThrownBy(() -> jdbc.update("delete from inv.stock_ledger where id = ?", id)).isInstanceOf(DataAccessException.class);
    }

    @Test void idempotencyKeyIsUniquePerSourceLineAndKind() {
        UUID doc = UUID.randomUUID();
        ledger("TEST", doc, "1", "ADJUST_IN", "5");
        assertThatThrownBy(() -> ledger("TEST", doc, "1", "ADJUST_IN", "5")).isInstanceOf(DataAccessException.class);
        ledger("TEST", doc, "2", "ADJUST_IN", "5");
        ledger("TEST", doc, "1", "ADJUST_OUT", "-5");
    }

    @Test void zeroQuantityAndUnknownKindsAreRejected() {
        assertThatThrownBy(() -> ledger("TEST", UUID.randomUUID(), "1", "ADJUST_IN", "0")).isInstanceOf(DataAccessException.class);
        assertThatThrownBy(() -> ledger("TEST", UUID.randomUUID(), "1", "MADE_UP", "1")).isInstanceOf(DataAccessException.class);
    }

    @Test void balancesCannotGoNegativeAndHaveOneRowPerKey() {
        UUID nil = new UUID(0, 0);
        jdbc.update("insert into inv.stock_balance(factory_id, warehouse_id, bin_key, item_id, lot_key, inventory_class, qty_on_hand) values (?, ?, ?, ?, ?, 'RAW', 5)",
                factory, warehouse, nil, item, nil);
        assertThatThrownBy(() -> jdbc.update("update inv.stock_balance set qty_on_hand = -1 where warehouse_id = ? and item_id = ?", warehouse, item)).isInstanceOf(DataAccessException.class);
        assertThatThrownBy(() -> jdbc.update("insert into inv.stock_balance(factory_id, warehouse_id, bin_key, item_id, lot_key, inventory_class, qty_on_hand) values (?, ?, ?, ?, ?, 'RAW', 1)",
                factory, warehouse, nil, item, nil)).isInstanceOf(DataAccessException.class);
    }

    @Test void serialNumbersAreUniquePerItem() {
        jdbc.update("insert into inv.serial_unit(id, item_id, serial_no, status, factory_id, inventory_class) values (?, ?, 'SN-1', 'IN_STOCK', ?, 'RAW')", UUID.randomUUID(), item, factory);
        assertThatThrownBy(() -> jdbc.update("insert into inv.serial_unit(id, item_id, serial_no, status, factory_id, inventory_class) values (?, ?, 'SN-1', 'IN_STOCK', ?, 'RAW')", UUID.randomUUID(), item, factory))
                .isInstanceOf(DataAccessException.class);
    }

    @Test void lotNumbersAreUniquePerItem() {
        jdbc.update("insert into inv.lot(id, item_id, lot_no) values (?, ?, 'L1')", UUID.randomUUID(), item);
        assertThatThrownBy(() -> jdbc.update("insert into inv.lot(id, item_id, lot_no) values (?, ?, 'L1')", UUID.randomUUID(), item)).isInstanceOf(DataAccessException.class);
    }

    @Test void adjustmentStatusIsConstrained() {
        assertThatThrownBy(() -> jdbc.update("insert into inv.adjustment(id, no, factory_id, warehouse_id, reason, status) values (?, ?, ?, ?, 'r', 'BOGUS')",
                UUID.randomUUID(), "ADJ-" + UUID.randomUUID(), factory, warehouse)).isInstanceOf(DataAccessException.class);
    }

    @Test void inventoryPermissionsAndGrantsAreSeeded() {
        List<String> permissions = jdbc.queryForList("select code from iam.permission where code in ('INV_VIEW','INV_ADJUST','INV_ADJUST_APPROVE') order by code", String.class);
        assertThat(permissions).containsExactly("INV_ADJUST", "INV_ADJUST_APPROVE", "INV_VIEW");
        assertThat(grants("SUPER_ADMIN")).containsExactly("INV_ADJUST", "INV_ADJUST_APPROVE", "INV_VIEW");
        assertThat(grants("FACTORY_MANAGER")).containsExactly("INV_ADJUST", "INV_ADJUST_APPROVE", "INV_VIEW");
        assertThat(grants("VIEWER")).containsExactly("INV_VIEW");
    }

    private List<String> grants(String role) {
        return jdbc.queryForList("select rp.permission_code from iam.role_permission rp join iam.role r on r.id = rp.role_id where r.code = ? and rp.permission_code in ('INV_VIEW','INV_ADJUST','INV_ADJUST_APPROVE') order by 1", String.class, role);
    }
}

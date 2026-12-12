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

class ProcurementSchemaIT extends PostgresIT {

    @Autowired JdbcTemplate jdbc;
    UUID item, supplier, po, factory;

    @BeforeEach
    void fixture() {
        item = UUID.randomUUID();
        supplier = UUID.randomUUID();
        po = UUID.randomUUID();
        factory = UUID.randomUUID();
        jdbc.update("insert into item.item(id, code, name, kind, base_uom) values (?, ?, 'P item', 'RAW_MATERIAL', 'KG')", item, "PR" + item.toString().substring(0, 8).toUpperCase());
        jdbc.update("insert into proc.supplier(id, code, name) values (?, ?, 'Acme')", supplier, "S" + supplier.toString().substring(0, 8));
        jdbc.update("insert into proc.purchase_order(id, no, factory_id, supplier_id) values (?, ?, ?, ?)", po, "PO-" + po, factory, supplier);
    }

    private void poLine(int no, String qty, String received) {
        jdbc.update("insert into proc.purchase_order_line(id, po_id, line_no, item_id, qty, uom, received_qty) values (?, ?, ?, ?, ?::numeric, 'KG', ?::numeric)",
                UUID.randomUUID(), po, no, item, qty, received);
    }

    @Test void supplierCodeIsUnique() {
        assertThatThrownBy(() -> jdbc.update("insert into proc.supplier(id, code, name) select ?, code, 'Dup' from proc.supplier where id = ?", UUID.randomUUID(), supplier))
                .isInstanceOf(DataAccessException.class);
    }

    @Test void poLineQuantitiesAreConstrained() {
        poLine(1, "5", "0");
        assertThatThrownBy(() -> poLine(2, "0", "0")).isInstanceOf(DataAccessException.class);
        assertThatThrownBy(() -> poLine(3, "-1", "0")).isInstanceOf(DataAccessException.class);
        assertThatThrownBy(() -> poLine(4, "5", "-1")).isInstanceOf(DataAccessException.class);
        assertThatThrownBy(() -> jdbc.update("update proc.purchase_order_line set received_base = -1 where po_id = ?", po)).isInstanceOf(DataAccessException.class);
        assertThatThrownBy(() -> poLine(1, "5", "0")).isInstanceOf(DataAccessException.class);
    }

    @Test void statusesAreConstrained() {
        assertThatThrownBy(() -> jdbc.update("update proc.purchase_order set status = 'BOGUS' where id = ?", po)).isInstanceOf(DataAccessException.class);
        UUID gr = UUID.randomUUID();
        assertThatThrownBy(() -> jdbc.update("insert into proc.goods_receipt(id, no, factory_id, warehouse_id, supplier_id, status) values (?, ?, ?, ?, ?, 'BOGUS')",
                gr, "GRN-" + gr, factory, UUID.randomUUID(), supplier)).isInstanceOf(DataAccessException.class);
    }

    @Test void receiptLinesNeedPositiveQuantityAndKnownClass() {
        UUID gr = UUID.randomUUID();
        jdbc.update("insert into proc.goods_receipt(id, no, factory_id, warehouse_id, supplier_id) values (?, ?, ?, ?, ?)", gr, "GRN-" + gr, factory, UUID.randomUUID(), supplier);
        String sql = "insert into proc.goods_receipt_line(id, receipt_id, line_no, item_id, qty, uom, inventory_class) values (?, ?, ?, ?, ?::numeric, 'KG', ?)";
        jdbc.update(sql, UUID.randomUUID(), gr, 1, item, "5", "RAW");
        assertThatThrownBy(() -> jdbc.update(sql, UUID.randomUUID(), gr, 2, item, "0", "RAW")).isInstanceOf(DataAccessException.class);
        assertThatThrownBy(() -> jdbc.update(sql, UUID.randomUUID(), gr, 3, item, "-2", "RAW")).isInstanceOf(DataAccessException.class);
        assertThatThrownBy(() -> jdbc.update(sql, UUID.randomUUID(), gr, 4, item, "2", "FG")).isInstanceOf(DataAccessException.class);
    }

    private List<String> permissionsOf(String role) {
        return jdbc.queryForList("select rp.permission_code from iam.role_permission rp join iam.role r on r.id = rp.role_id where r.code = ? and rp.permission_code in ('PROC_VIEW','PROC_MANAGE','PROC_APPROVE','INV_RECEIVE') order by 1",
                String.class, role);
    }

    @Test void permissionsAreSeededPerRole() {
        assertThat(permissionsOf("SUPER_ADMIN")).containsExactly("INV_RECEIVE", "PROC_APPROVE", "PROC_MANAGE", "PROC_VIEW");
        assertThat(permissionsOf("FACTORY_MANAGER")).containsExactly("INV_RECEIVE", "PROC_APPROVE", "PROC_MANAGE", "PROC_VIEW");
        assertThat(permissionsOf("VIEWER")).containsExactly("PROC_VIEW");
    }
}

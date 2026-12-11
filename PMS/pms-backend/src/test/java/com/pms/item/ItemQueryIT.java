package com.pms.item;

import static org.assertj.core.api.Assertions.assertThat;

import com.pms.support.PostgresIT;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;

class ItemQueryIT extends PostgresIT {

    @Autowired ItemQuery items;
    @Autowired JdbcTemplate jdbc;

    private UUID item(boolean lot, boolean serial, Integer shelfLife, String status) {
        UUID id = UUID.randomUUID();
        jdbc.update("insert into item.item(id, code, name, kind, base_uom, is_lot_tracked, is_serial_tracked, shelf_life_days, status) values (?, ?, 'Q item', 'RAW_MATERIAL', 'KG', ?, ?, ?, ?)",
                id, "Q" + id.toString().substring(0, 10).toUpperCase(), lot, serial, shelfLife, status);
        return id;
    }

    private void activation(UUID item, UUID factory, boolean active) {
        jdbc.update("insert into item.item_factory(id, item_id, factory_id, active) values (?, ?, ?, ?)", UUID.randomUUID(), item, factory, active);
    }

    @Test void findMapsTrackingFlagsBaseUomAndShelfLife() {
        UUID id = item(true, false, 30, "ACTIVE");
        ItemInfo info = items.find(id).orElseThrow();
        assertThat(info.id()).isEqualTo(id);
        assertThat(info.baseUom()).isEqualTo("KG");
        assertThat(info.lotTracked()).isTrue();
        assertThat(info.serialTracked()).isFalse();
        assertThat(info.shelfLifeDays()).isEqualTo(30);
        assertThat(info.active()).isTrue();
        assertThat(items.find(item(false, true, null, "INACTIVE")).orElseThrow().active()).isFalse();
        assertThat(items.find(UUID.randomUUID())).isEmpty();
    }

    @Test void isActiveInFactoryNeedsAnActiveMasterAndAnActiveActivation() {
        UUID f = UUID.randomUUID(), other = UUID.randomUUID();
        UUID ok = item(false, false, null, "ACTIVE");
        activation(ok, f, true);
        assertThat(items.isActiveInFactory(ok, f)).isTrue();
        assertThat(items.isActiveInFactory(ok, other)).isFalse();

        UUID off = item(false, false, null, "ACTIVE");
        activation(off, f, false);
        assertThat(items.isActiveInFactory(off, f)).isFalse();

        UUID inactiveMaster = item(false, false, null, "INACTIVE");
        activation(inactiveMaster, f, true);
        assertThat(items.isActiveInFactory(inactiveMaster, f)).isFalse();
        assertThat(items.isActiveInFactory(UUID.randomUUID(), f)).isFalse();
    }
}

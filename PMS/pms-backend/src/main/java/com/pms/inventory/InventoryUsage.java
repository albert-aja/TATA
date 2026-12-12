package com.pms.inventory;

import com.pms.item.ItemUsageChecker;
import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

/** An item with ledger history can no longer change its tracking configuration. */
@Component
class InventoryUsage implements ItemUsageChecker {

    private final JdbcTemplate jdbc;

    InventoryUsage(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    public boolean isUsed(UUID itemId) {
        Boolean used = jdbc.queryForObject("select exists(select 1 from inv.stock_ledger where item_id = ?)", Boolean.class, itemId);
        return Boolean.TRUE.equals(used);
    }
}

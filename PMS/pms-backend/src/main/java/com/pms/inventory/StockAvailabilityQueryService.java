package com.pms.inventory;

import java.math.BigDecimal;
import java.sql.Timestamp;
import java.time.Clock;
import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Summarizes non-expired AVAILABLE on-hand, reserved, and unreserved stock per item in a factory. */
@Service
@Transactional(readOnly = true)
class StockAvailabilityQueryService implements StockAvailabilityQuery {

    private final NamedParameterJdbcTemplate jdbc;
    private final Clock clock;

    StockAvailabilityQueryService(NamedParameterJdbcTemplate jdbc, Clock clock) {
        this.jdbc = jdbc;
        this.clock = clock;
    }

    @Override
    public Map<UUID, ItemAvailability> factoryAvailability(UUID factoryId, Collection<UUID> itemIds, Set<InventoryClass> classes) {
        if (factoryId == null || itemIds == null || itemIds.isEmpty() || classes == null || classes.isEmpty()) {
            return Map.of();
        }
        List<String> classNames = classes.stream().map(InventoryClass::name).toList();
        MapSqlParameterSource params = new MapSqlParameterSource()
                .addValue("factoryId", factoryId)
                .addValue("itemIds", itemIds)
                .addValue("classes", classNames)
                .addValue("now", Timestamp.from(clock.instant()));
        Map<UUID, ItemAvailability> out = new HashMap<>();
        jdbc.query("""
                select b.item_id,
                       coalesce(sum(b.qty_on_hand), 0) as on_hand_base,
                       coalesce(sum(b.qty_reserved), 0) as reserved_base,
                       coalesce(sum(greatest(b.qty_on_hand - b.qty_reserved, 0)), 0) as available_base
                  from inv.stock_balance b
                  left join inv.lot l on l.id = b.lot_id
                 where b.factory_id = :factoryId
                   and b.item_id in (:itemIds)
                   and b.inventory_class in (:classes)
                   and b.qty_on_hand > 0
                   and (l.id is null or (l.status = 'AVAILABLE' and (l.expires_at is null or l.expires_at > :now)))
                 group by b.item_id""",
                params,
                rs -> {
                    UUID itemId = rs.getObject("item_id", UUID.class);
                    BigDecimal onHand = rs.getBigDecimal("on_hand_base");
                    BigDecimal reserved = rs.getBigDecimal("reserved_base");
                    BigDecimal available = rs.getBigDecimal("available_base");
                    out.put(itemId, new ItemAvailability(itemId, onHand, reserved, available));
                });
        return out;
    }
}

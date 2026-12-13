package com.pms.item;

import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.json.JsonMapper;

@Service
@Transactional(readOnly = true)
class ItemQueryService implements ItemQuery {

    private final ItemRepository items;
    private final CategoryRepository categories;
    private final ItemFactoryRepository itemFactories;
    private final JdbcTemplate jdbc;
    private final JsonMapper json;

    ItemQueryService(ItemRepository items, CategoryRepository categories, ItemFactoryRepository itemFactories,
                     JdbcTemplate jdbc, JsonMapper json) {
        this.items = items;
        this.categories = categories;
        this.itemFactories = itemFactories;
        this.jdbc = jdbc;
        this.json = json;
    }

    @Override
    public Optional<ItemInfo> find(UUID itemId) {
        return items.findById(itemId).map(i -> new ItemInfo(i.getId(), i.getCode(), i.getName(), i.getBaseUom(), i.isLotTracked(),
                i.isSerialTracked(), i.getShelfLifeDays(), i.getStatus() == ItemStatus.ACTIVE, i.getKind().name(),
                parseMap(i.getLotPolicy()), parseMap(i.getSerialPolicy()), i.getCategoryId(), i.getGtin(), i.getCostGranularity().name()));
    }

    @Override
    public Optional<CategoryInfo> findCategory(UUID categoryId) {
        return categories.findById(categoryId).map(c -> new CategoryInfo(c.getId(), c.getCode(), c.getName(), c.isActive()));
    }

    @Override
    public boolean isActiveInFactory(UUID itemId, UUID factoryId) {
        return items.findById(itemId).filter(i -> i.getStatus() == ItemStatus.ACTIVE).isPresent()
                && itemFactories.findByItemIdAndFactoryId(itemId, factoryId).map(ItemFactory::isActive).orElse(false);
    }

    @Override
    public List<ReorderTarget> activeReorderTargets() {
        return jdbc.query("""
                select f.factory_id, f.item_id, i.code, i.name, i.base_uom, f.reorder_point, f.safety_stock
                  from item.item_factory f
                  join item.item i on i.id = f.item_id
                 where f.active = true and i.status = 'ACTIVE' and f.reorder_point is not null
                 order by f.factory_id, i.code""",
                (rs, n) -> new ReorderTarget(
                        rs.getObject("factory_id", UUID.class),
                        rs.getObject("item_id", UUID.class),
                        rs.getString("code"),
                        rs.getString("name"),
                        rs.getString("base_uom"),
                        rs.getBigDecimal("reorder_point"),
                        rs.getBigDecimal("safety_stock")));
    }

    @SuppressWarnings("unchecked")
    private Map<String, Object> parseMap(String raw) {
        if (raw == null || raw.isBlank()) {
            return null;
        }
        Map<String, Object> parsed = json.readValue(raw, Map.class);
        return parsed == null || parsed.isEmpty() ? null : Map.copyOf(parsed);
    }
}

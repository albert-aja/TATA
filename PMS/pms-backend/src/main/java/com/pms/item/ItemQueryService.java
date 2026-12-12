package com.pms.item;

import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.json.JsonMapper;

@Service
@Transactional(readOnly = true)
class ItemQueryService implements ItemQuery {

    private final ItemRepository items;
    private final ItemFactoryRepository itemFactories;
    private final JsonMapper json;

    ItemQueryService(ItemRepository items, ItemFactoryRepository itemFactories, JsonMapper json) {
        this.items = items;
        this.itemFactories = itemFactories;
        this.json = json;
    }

    @Override
    public Optional<ItemInfo> find(UUID itemId) {
        return items.findById(itemId).map(i -> new ItemInfo(i.getId(), i.getCode(), i.getName(), i.getBaseUom(), i.isLotTracked(),
                i.isSerialTracked(), i.getShelfLifeDays(), i.getStatus() == ItemStatus.ACTIVE, i.getKind().name(),
                parseMap(i.getLotPolicy()), parseMap(i.getSerialPolicy())));
    }

    @Override
    public boolean isActiveInFactory(UUID itemId, UUID factoryId) {
        return items.findById(itemId).filter(i -> i.getStatus() == ItemStatus.ACTIVE).isPresent()
                && itemFactories.findByItemIdAndFactoryId(itemId, factoryId).map(ItemFactory::isActive).orElse(false);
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

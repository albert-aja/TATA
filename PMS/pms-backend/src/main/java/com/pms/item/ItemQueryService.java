package com.pms.item;

import java.util.Optional;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@Transactional(readOnly = true)
class ItemQueryService implements ItemQuery {

    private final ItemRepository items;
    private final ItemFactoryRepository itemFactories;

    ItemQueryService(ItemRepository items, ItemFactoryRepository itemFactories) {
        this.items = items;
        this.itemFactories = itemFactories;
    }

    @Override
    public Optional<ItemInfo> find(UUID itemId) {
        return items.findById(itemId).map(i -> new ItemInfo(i.getId(), i.getCode(), i.getName(), i.getBaseUom(), i.isLotTracked(),
                i.isSerialTracked(), i.getShelfLifeDays(), i.getStatus() == ItemStatus.ACTIVE, i.getKind().name()));
    }

    @Override
    public boolean isActiveInFactory(UUID itemId, UUID factoryId) {
        return items.findById(itemId).filter(i -> i.getStatus() == ItemStatus.ACTIVE).isPresent()
                && itemFactories.findByItemIdAndFactoryId(itemId, factoryId).map(ItemFactory::isActive).orElse(false);
    }
}

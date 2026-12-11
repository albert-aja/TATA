package com.pms.item;

import java.util.List;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;

interface CategoryRepository extends JpaRepository<Category, UUID> {
    boolean existsByCodeIgnoreCase(String code);
    List<Category> findAllByParentId(UUID parentId);
}

interface ItemRepository extends JpaRepository<Item, UUID>, org.springframework.data.jpa.repository.JpaSpecificationExecutor<Item> {
    boolean existsByCodeIgnoreCase(String code);
}

interface ItemFactoryRepository extends JpaRepository<ItemFactory, UUID> {
    java.util.Optional<ItemFactory> findByItemIdAndFactoryId(UUID itemId, UUID factoryId);
    List<ItemFactory> findAllByFactoryId(UUID factoryId);
    List<ItemFactory> findAllByItemId(UUID itemId);
}

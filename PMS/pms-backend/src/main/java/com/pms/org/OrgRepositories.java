package com.pms.org;

import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;

interface OrganizationRepository extends JpaRepository<Organization, UUID> {
    Optional<Organization> findByCode(String code);
}

interface LegalEntityRepository extends JpaRepository<LegalEntity, UUID> {
    boolean existsByCode(String code);
    List<LegalEntity> findAllByIdIn(Collection<UUID> ids);
}

interface FactoryRepository extends JpaRepository<Factory, UUID>, JpaSpecificationExecutor<Factory> {
    boolean existsByCode(String code);
}

interface WarehouseRepository extends JpaRepository<Warehouse, UUID>, JpaSpecificationExecutor<Warehouse> {
    boolean existsByFactoryIdAndCode(UUID factoryId, String code);
    List<Warehouse> findAllByFactoryId(UUID factoryId);
}

interface BinRepository extends JpaRepository<Bin, UUID> {
    boolean existsByWarehouseIdAndCode(UUID warehouseId, String code);
    List<Bin> findAllByWarehouseIdOrderByCode(UUID warehouseId);
}

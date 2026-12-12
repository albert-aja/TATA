package com.pms.procurement;

import java.util.List;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;

interface SupplierRepository extends JpaRepository<Supplier, UUID> {
    boolean existsByCodeIgnoreCase(String code);
    List<Supplier> findAllByActive(boolean active);
}

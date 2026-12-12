package com.pms.procurement;

import java.util.Optional;
import java.util.UUID;

/** Supplier lookups for the other procurement services. */
interface SupplierQuery {
    record SupplierInfo(UUID id, String code, String name, boolean active) { }

    Optional<SupplierInfo> find(UUID id);
}

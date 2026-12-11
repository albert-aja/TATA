package com.pms.platform.scope;

import java.util.Collection;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

/**
 * Resolved access scope of one user for one request. Built from effective grants only.
 * ORG ⇒ all factories; LEGAL_ENTITY ⇒ that entity's factories; FACTORY ⇒ that factory (and its warehouses);
 * WAREHOUSE ⇒ only that warehouse.
 */
public final class ScopeContext {

    private static final ScopeContext EMPTY = new ScopeContext(Map.of(), Map.of(), Set.of(), Set.of(), ScopeCatalogHolder.NONE);

    private final Map<String, Set<UUID>> factoriesByPermission;
    private final Map<String, Set<UUID>> warehousesByPermission;
    private final Set<String> permissions;
    private final Set<String> orgWide;
    private final ScopeCatalog catalog;

    private ScopeContext(Map<String, Set<UUID>> factories, Map<String, Set<UUID>> warehouses,
                         Set<String> permissions, Set<String> orgWide, ScopeCatalog catalog) {
        this.factoriesByPermission = factories;
        this.warehousesByPermission = warehouses;
        this.permissions = permissions;
        this.orgWide = orgWide;
        this.catalog = catalog;
    }

    public static ScopeContext empty() {
        return EMPTY;
    }

    public static ScopeContext of(Collection<ScopeGrantView> grants, ScopeCatalog catalog) {
        Map<String, Set<UUID>> factories = new HashMap<>();
        Map<String, Set<UUID>> warehouses = new HashMap<>();
        Set<String> permissions = new HashSet<>();
        Set<String> orgWide = new HashSet<>();
        for (ScopeGrantView g : grants) {
            permissions.add(g.permissionCode());
            switch (g.scopeType()) {
                case "ORG" -> {
                    orgWide.add(g.permissionCode());
                    factories.computeIfAbsent(g.permissionCode(), k -> new HashSet<>()).addAll(catalog.allFactories());
                }
                case "LEGAL_ENTITY" -> factories.computeIfAbsent(g.permissionCode(), k -> new HashSet<>())
                        .addAll(catalog.factoriesOfLegalEntity(g.scopeId()));
                case "FACTORY" -> factories.computeIfAbsent(g.permissionCode(), k -> new HashSet<>()).add(g.scopeId());
                case "WAREHOUSE" -> warehouses.computeIfAbsent(g.permissionCode(), k -> new HashSet<>()).add(g.scopeId());
                default -> throw new IllegalArgumentException("Unknown scope type " + g.scopeType());
            }
        }
        return new ScopeContext(factories, warehouses, Set.copyOf(permissions), Set.copyOf(orgWide), catalog);
    }

    public Set<String> permissions() {
        return permissions;
    }

    /** True when the permission is held with ORG scope (organization-wide), required for global admin actions. */
    public boolean isOrgWide(String permission) {
        return orgWide.contains(permission);
    }

    public Set<String> orgWidePermissions() {
        return orgWide;
    }

    public Set<UUID> factoryIds(String permission) {
        return Set.copyOf(factoriesByPermission.getOrDefault(permission, Set.of()));
    }

    /** Warehouses granted directly (WAREHOUSE scope). Warehouses of a granted factory are covered by {@link #can}. */
    public Set<UUID> warehouseIds(String permission) {
        return Set.copyOf(warehousesByPermission.getOrDefault(permission, Set.of()));
    }

    public boolean can(String permission, UUID factoryId) {
        return factoryId != null && factoriesByPermission.getOrDefault(permission, Set.of()).contains(factoryId);
    }

    public boolean canWarehouse(String permission, UUID factoryId, UUID warehouseId) {
        if (can(permission, factoryId)) {
            return true;
        }
        if (warehouseId == null || !warehousesByPermission.getOrDefault(permission, Set.of()).contains(warehouseId)) {
            return false;
        }
        Optional<UUID> actualFactory = catalog.factoryOfWarehouse(warehouseId);
        return actualFactory.isPresent() && actualFactory.get().equals(factoryId);
    }

    private static final class ScopeCatalogHolder {
        static final ScopeCatalog NONE = new ScopeCatalog() {
            public Set<UUID> allFactories() { return Set.of(); }
            public Set<UUID> factoriesOfLegalEntity(UUID id) { return Set.of(); }
            public Optional<UUID> factoryOfWarehouse(UUID id) { return Optional.empty(); }
        };
    }
}

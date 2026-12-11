package com.pms.org;

import com.pms.platform.scope.ScopeCatalog;
import java.util.HashSet;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

/** The org module answers location questions for the platform scope resolver. */
@Component
class OrgScopeCatalog implements ScopeCatalog {

    private final JdbcTemplate jdbc;

    OrgScopeCatalog(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    public Set<UUID> allFactories() {
        return new HashSet<>(jdbc.queryForList("select id from org.factory where active", UUID.class));
    }

    @Override
    public Set<UUID> factoriesOfLegalEntity(UUID legalEntityId) {
        return new HashSet<>(jdbc.queryForList(
                "select id from org.factory where active and legal_entity_id = ?", UUID.class, legalEntityId));
    }

    @Override
    public Optional<UUID> factoryOfWarehouse(UUID warehouseId) {
        return jdbc.queryForList("select factory_id from org.warehouse where id = ?", UUID.class, warehouseId)
                .stream().findFirst();
    }
}

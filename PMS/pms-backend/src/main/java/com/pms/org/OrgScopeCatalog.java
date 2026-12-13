package com.pms.org;

import com.pms.platform.scope.FactoryDirectory;
import com.pms.platform.scope.LocationDirectory;
import com.pms.platform.scope.ScopeCatalog;
import com.pms.platform.scope.WorkstationDirectory;
import java.util.List;
import java.util.HashSet;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

/** The org module answers location questions for the platform scope resolver. */
@Component
class OrgScopeCatalog implements ScopeCatalog, LocationDirectory, FactoryDirectory, WorkstationDirectory {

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

    @Override
    public Optional<String> name(String scopeType, UUID scopeId) {
        String table = switch (scopeType) {
            case "LEGAL_ENTITY" -> "org.legal_entity";
            case "FACTORY" -> "org.factory";
            case "WAREHOUSE" -> "org.warehouse";
            default -> null;
        };
        if (table == null || scopeId == null) {
            return Optional.empty();
        }
        return jdbc.queryForList("select name from " + table + " where id = ?", String.class, scopeId).stream().findFirst();
    }

    @Override
    public Optional<UUID> warehouseOfBin(UUID binId) {
        return jdbc.queryForList("select warehouse_id from org.bin where id = ?", UUID.class, binId).stream().findFirst();
    }

    @Override
    public Optional<FactoryRef> find(UUID factoryId) {
        return jdbc.query("""
                select f.id, f.code, f.timezone, f.legal_entity_id, le.code as legal_entity_code
                  from org.factory f
                  join org.legal_entity le on le.id = f.legal_entity_id
                 where f.id = ?""",
                (rs, i) -> new FactoryRef(
                        rs.getObject("id", UUID.class),
                        rs.getString("code"),
                        rs.getString("timezone"),
                        rs.getObject("legal_entity_id", UUID.class),
                        rs.getString("legal_entity_code")),
                factoryId).stream().findFirst();
    }

    @Override
    public boolean exists(String scopeType, UUID scopeId) {
        String table = switch (scopeType) {
            case "ORG" -> null;
            case "LEGAL_ENTITY" -> "org.legal_entity";
            case "FACTORY" -> "org.factory";
            case "WAREHOUSE" -> "org.warehouse";
            default -> throw new IllegalArgumentException("Unknown scope type " + scopeType);
        };
        if (table == null) {
            return true;
        }
        Integer n = jdbc.queryForObject("select count(*) from " + table + " where id = ?", Integer.class, scopeId);
        return n != null && n > 0;
    }

    @Override
    public Optional<WorkstationRef> findWorkstation(UUID workstationId) {
        return jdbc.query("select id, factory_id, code, name, type, active from org.workstation where id = ?", this::workstation, workstationId).stream().findFirst();
    }

    @Override
    public List<WorkstationRef> workstationsOfFactory(UUID factoryId) {
        return jdbc.query("select id, factory_id, code, name, type, active from org.workstation where factory_id = ? order by code", this::workstation, factoryId);
    }

    private WorkstationRef workstation(java.sql.ResultSet rs, int i) throws java.sql.SQLException {
        return new WorkstationRef(rs.getObject("id", UUID.class), rs.getObject("factory_id", UUID.class), rs.getString("code"), rs.getString("name"),
                rs.getString("type"), rs.getBoolean("active"));
    }
}

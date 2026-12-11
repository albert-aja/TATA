package com.pms.org;

import static org.assertj.core.api.Assertions.assertThat;

import com.pms.platform.scope.FactoryDirectory;
import com.pms.platform.scope.LocationDirectory;
import com.pms.support.PostgresIT;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;

class DirectoriesIT extends PostgresIT {

    @Autowired FactoryDirectory factories;
    @Autowired LocationDirectory locations;
    @Autowired JdbcTemplate jdbc;

    @Test void factoryDirectoryReturnsCodeAndTimezoneAndNothingForUnknownIds() {
        String tag = UUID.randomUUID().toString().substring(0, 6).toUpperCase();
        UUID org = UUID.randomUUID(), le = UUID.randomUUID(), f = UUID.randomUUID();
        jdbc.update("insert into org.organization(id, code, name) values (?, ?, 'O')", org, "OD" + tag);
        jdbc.update("insert into org.legal_entity(id, organization_id, code, name) values (?, ?, ?, 'LE')", le, org, "LD" + tag);
        jdbc.update("insert into org.factory(id, organization_id, legal_entity_id, code, name, timezone) values (?, ?, ?, ?, 'F', 'Asia/Jakarta')", f, org, le, "FD" + tag);
        var ref = factories.find(f).orElseThrow();
        assertThat(ref.code()).isEqualTo("FD" + tag);
        assertThat(ref.timezone()).isEqualTo("Asia/Jakarta");
        assertThat(factories.find(UUID.randomUUID())).isEmpty();
    }

    @Test void warehouseOfBinResolvesTheOwningWarehouse() {
        String tag = UUID.randomUUID().toString().substring(0, 6).toUpperCase();
        UUID org = UUID.randomUUID(), le = UUID.randomUUID(), f = UUID.randomUUID(), w = UUID.randomUUID(), b = UUID.randomUUID();
        jdbc.update("insert into org.organization(id, code, name) values (?, ?, 'O')", org, "OB" + tag);
        jdbc.update("insert into org.legal_entity(id, organization_id, code, name) values (?, ?, ?, 'LE')", le, org, "LB" + tag);
        jdbc.update("insert into org.factory(id, organization_id, legal_entity_id, code, name) values (?, ?, ?, ?, 'F')", f, org, le, "FB" + tag);
        jdbc.update("insert into org.warehouse(id, factory_id, code, name) values (?, ?, 'W', 'W')", w, f);
        jdbc.update("insert into org.bin(id, warehouse_id, code) values (?, ?, 'B-01')", b, w);
        assertThat(locations.warehouseOfBin(b)).contains(w);
        assertThat(locations.warehouseOfBin(UUID.randomUUID())).isEmpty();
    }
}

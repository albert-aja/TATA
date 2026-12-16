package com.pms.security;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.pms.support.PostgresIT;
import com.zaxxer.hikari.HikariConfig;
import com.zaxxer.hikari.HikariDataSource;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.UUID;
import javax.sql.DataSource;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.DataAccessException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * A8 RLS Spike verification against real PostgreSQL (doc 11 §4.2):
 * role privileges, fail-closed defaults, HikariCP connection-pool leakage, and WITH CHECK isolation.
 */
class RlsSpikeIT extends PostgresIT {

    @Autowired
    JdbcTemplate adminJdbc;

    @Autowired
    DataSource adminDataSource;

    @Test
    void nonOwnerRoleFailClosedPoolLeakageAndWithCheckHold() throws Exception {
        String spikeSql = Files.readString(Path.of("../ops/rls-spike/rls_spike.sql"));
        adminJdbc.execute(spikeSql);

        UUID legalEntity = UUID.randomUUID();
        UUID factoryA = UUID.randomUUID();
        UUID factoryB = UUID.randomUUID();
        adminJdbc.update("insert into org.legal_entity (id, code, name) values (?, ?, ?)",
                legalEntity, "LE-RLS", "RLS Spike Entity");
        adminJdbc.update("insert into org.factory (id, legal_entity_id, code, name, timezone) values (?, ?, ?, ?, ?)",
                factoryA, legalEntity, "FAC-A", "Factory A", "UTC");
        adminJdbc.update("insert into org.factory (id, legal_entity_id, code, name, timezone) values (?, ?, ?, ?, ?)",
                factoryB, legalEntity, "FAC-B", "Factory B", "UTC");

        UUID uomId = adminJdbc.queryForObject("select id from item.uom limit 1", UUID.class);
        UUID itemId = UUID.randomUUID();
        adminJdbc.update(
                "insert into item.item (id, code, name, kind, base_uom_id, track_lot, track_serial) values (?, ?, ?, 'FG', ?, false, false)",
                itemId, "RLS-ITEM-1", "RLS Item", uomId);

        UUID woA = UUID.randomUUID();
        UUID woB = UUID.randomUUID();
        adminJdbc.update(
                "insert into wo.work_order (id, no, factory_id, item_id, planned_qty, uom_id, status) values (?, ?, ?, ?, 10, ?, 'DRAFT')",
                woA, "WO-RLS-A", factoryA, itemId, uomId);
        adminJdbc.update(
                "insert into wo.work_order (id, no, factory_id, item_id, planned_qty, uom_id, status) values (?, ?, ?, ?, 10, ?, 'DRAFT')",
                woB, "WO-RLS-B", factoryB, itemId, uomId);

        HikariConfig cfg = new HikariConfig();
        cfg.setJdbcUrl(adminDataSource.unwrap(HikariDataSource.class).getJdbcUrl());
        cfg.setUsername("pms_app");
        cfg.setPassword("pms_app_spike");
        cfg.setMaximumPoolSize(1);

        try (HikariDataSource appDs = new HikariDataSource(cfg)) {
            JdbcTemplate appJdbc = new JdbcTemplate(appDs);
            TransactionTemplate appTx = new TransactionTemplate(new DataSourceTransactionManager(appDs));

            // 1. Non-owner role cannot disable RLS
            assertThatThrownBy(() -> appJdbc.execute("alter table wo.work_order disable row level security"))
                    .isInstanceOf(DataAccessException.class);

            // 2. Fail closed when pms.factory_ids is unset
            Integer unscopedCount = appTx.execute(s ->
                    appJdbc.queryForObject("select count(*) from wo.work_order", Integer.class));
            assertThat(unscopedCount).isZero();

            // 3. Scoped tx sees only Factory A; rollback/commit on single-connection pool leaks nothing
            Integer scopedA = appTx.execute(s -> {
                appJdbc.query("select set_config('pms.factory_ids', ?, true)", rs -> {}, factoryA.toString());
                return appJdbc.queryForObject("select count(*) from wo.work_order", Integer.class);
            });
            assertThat(scopedA).isEqualTo(1);

            Integer afterCommitUnscoped = appTx.execute(s ->
                    appJdbc.queryForObject("select count(*) from wo.work_order", Integer.class));
            assertThat(afterCommitUnscoped).isZero();

            // 4. WITH CHECK blocks cross-factory INSERT or UPDATE by pms_app
            assertThatThrownBy(() -> appTx.execute(s -> {
                appJdbc.query("select set_config('pms.factory_ids', ?, true)", rs -> {}, factoryA.toString());
                appJdbc.update(
                        "insert into wo.work_order (id, no, factory_id, item_id, planned_qty, uom_id, status) values (?, ?, ?, ?, 5, ?, 'DRAFT')",
                        UUID.randomUUID(), "WO-RLS-CROSS", factoryB, itemId, uomId);
                return null;
            })).isInstanceOf(DataAccessException.class);
        }
    }
}

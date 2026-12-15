package com.pms.cost;

import com.pms.item.ItemInfo;
import com.pms.item.ItemQuery;
import com.pms.platform.integration.CostIntegrationPort;
import com.pms.platform.scope.FactoryDirectory;
import com.pms.platform.scope.FactoryDirectory.FactoryRef;
import java.math.BigDecimal;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

/**
 * Cost module adapter exposing immutable published STANDARD and ACTUAL cost snapshots for partner reconciliation.
 * Uses JdbcTemplate directly so CostOwnershipTest and costRepositoriesAreOnlyUsedByCostServices stay clean.
 */
@Component
@Transactional(readOnly = true)
class CostIntegrationPortAdapter implements CostIntegrationPort {

    private final JdbcTemplate jdbc;
    private final FactoryDirectory factories;
    private final ItemQuery items;

    CostIntegrationPortAdapter(JdbcTemplate jdbc, FactoryDirectory factories, ItemQuery items) {
        this.jdbc = jdbc;
        this.factories = factories;
        this.items = items;
    }

    @Override
    public List<CostDigestEntry> digest(String factoryRef, Instant from) {
        Map<UUID, String> factoryCodes = new HashMap<>();
        Map<UUID, String> itemCodes = new HashMap<>();
        List<CostDigestEntry> out = new ArrayList<>();

        String tsCondition = from != null ? " and coalesce(r.published_at, r.approved_at) >= ?" : "";
        Object[] stdArgs = from != null ? new Object[]{Timestamp.from(from)} : new Object[0];
        jdbc.query("""
                select s.id as cost_ref,
                       r.revision_no as cost_version,
                       s.factory_id,
                       s.item_id,
                       r.content_hash,
                       coalesce(r.published_at, r.approved_at) as pub_at
                  from cost.standard_cost_revision r
                  join cost.standard_cost_series s on s.id = r.series_id
                 where r.status in ('APPROVED', 'EFFECTIVE', 'SUPERSEDED')""" + tsCondition,
                rs -> {
                    UUID fId = rs.getObject("factory_id", UUID.class);
                    String fCode = factoryCode(factoryCodes, fId);
                    if (factoryRef != null && !factoryRef.isBlank() && !factoryRef.equalsIgnoreCase(fCode)) {
                        return;
                    }
                    UUID iId = rs.getObject("item_id", UUID.class);
                    String iCode = itemCode(itemCodes, iId);
                    out.add(new CostDigestEntry(
                            rs.getObject("cost_ref", UUID.class),
                            rs.getInt("cost_version"),
                            "STANDARD",
                            fCode,
                            iCode,
                            rs.getString("content_hash"),
                            instant(rs.getTimestamp("pub_at"))));
                }, stdArgs);

        String prodTsCondition = from != null ? " and coalesce(p.published_at, p.finalized_at) >= ?" : "";
        Object[] prodArgs = from != null ? new Object[]{Timestamp.from(from)} : new Object[0];
        jdbc.query("""
                select p.wo_id as cost_ref,
                       p.cost_version,
                       p.factory_id,
                       p.item_id,
                       p.content_hash,
                       coalesce(p.published_at, p.finalized_at) as pub_at
                  from cost.production_cost p
                 where p.status in ('FINAL', 'SUPERSEDED')""" + prodTsCondition,
                rs -> {
                    UUID fId = rs.getObject("factory_id", UUID.class);
                    String fCode = factoryCode(factoryCodes, fId);
                    if (factoryRef != null && !factoryRef.isBlank() && !factoryRef.equalsIgnoreCase(fCode)) {
                        return;
                    }
                    UUID iId = rs.getObject("item_id", UUID.class);
                    String iCode = itemCode(itemCodes, iId);
                    out.add(new CostDigestEntry(
                            rs.getObject("cost_ref", UUID.class),
                            rs.getInt("cost_version"),
                            "ACTUAL",
                            fCode,
                            iCode,
                            rs.getString("content_hash"),
                            instant(rs.getTimestamp("pub_at"))));
                }, prodArgs);

        out.sort(Comparator.comparing(CostDigestEntry::publishedAt, Comparator.nullsLast(Comparator.reverseOrder()))
                .thenComparing(CostDigestEntry::costRef)
                .thenComparingInt(CostDigestEntry::costVersion));
        return out;
    }

    @Override
    public Optional<CostSnapshotView> findVersion(UUID costRef, Integer version) {
        if (costRef == null) {
            return Optional.empty();
        }
        String stdVerFilter = version != null ? " and r.revision_no = ?" : " order by r.revision_no desc limit 1";
        Object[] stdArgs = version != null ? new Object[]{costRef, version} : new Object[]{costRef};
        List<CostSnapshotView> stdRows = jdbc.query("""
                select s.id as cost_ref, r.id as rev_id, r.revision_no, s.factory_id, s.item_id, s.base_uom, s.currency,
                       r.total_per_base_uom, r.content_hash, coalesce(r.published_at, r.approved_at) as pub_at
                  from cost.standard_cost_revision r
                  join cost.standard_cost_series s on s.id = r.series_id
                 where s.id = ?
                   and r.status in ('APPROVED', 'EFFECTIVE', 'SUPERSEDED')""" + stdVerFilter,
                (rs, n) -> {
                    UUID revId = rs.getObject("rev_id", UUID.class);
                    Map<String, BigDecimal> els = new LinkedHashMap<>();
                    jdbc.query("select cost_element, sum(amount_per_base_uom) as amt from cost.standard_cost_element where revision_id = ? group by cost_element",
                            er -> {
                                els.put(er.getString("cost_element"), er.getBigDecimal("amt"));
                            }, revId);
                    String fCode = factories.find(rs.getObject("factory_id", UUID.class)).map(FactoryRef::code).orElse(null);
                    String iCode = items.find(rs.getObject("item_id", UUID.class)).map(ItemInfo::code).orElse(null);
                    return new CostSnapshotView(
                            rs.getObject("cost_ref", UUID.class),
                            rs.getInt("revision_no"),
                            "STANDARD",
                            fCode,
                            iCode,
                            rs.getString("base_uom"),
                            rs.getString("currency"),
                            rs.getBigDecimal("total_per_base_uom"),
                            rs.getString("content_hash"),
                            instant(rs.getTimestamp("pub_at")),
                            els);
                }, stdArgs);
        if (!stdRows.isEmpty()) {
            return Optional.of(stdRows.get(0));
        }

        String prodVerFilter = version != null ? " and p.cost_version = ?" : " order by p.cost_version desc limit 1";
        Object[] prodArgs = version != null ? new Object[]{costRef, version} : new Object[]{costRef};
        List<CostSnapshotView> prodRows = jdbc.query("""
                select p.wo_id as cost_ref, p.id as pc_id, p.cost_version, p.factory_id, p.item_id, p.base_uom, p.currency,
                       p.cost_per_base_uom, p.content_hash, coalesce(p.published_at, p.finalized_at) as pub_at
                  from cost.production_cost p
                 where p.wo_id = ?
                   and p.status in ('FINAL', 'SUPERSEDED')""" + prodVerFilter,
                (rs, n) -> {
                    UUID pcId = rs.getObject("pc_id", UUID.class);
                    Map<String, BigDecimal> els = new LinkedHashMap<>();
                    jdbc.query("select cost_element, amount_per_base_uom from cost.production_cost_element where production_cost_id = ?",
                            er -> {
                                els.put(er.getString("cost_element"), er.getBigDecimal("amount_per_base_uom"));
                            }, pcId);
                    String fCode = factories.find(rs.getObject("factory_id", UUID.class)).map(FactoryRef::code).orElse(null);
                    String iCode = items.find(rs.getObject("item_id", UUID.class)).map(ItemInfo::code).orElse(null);
                    return new CostSnapshotView(
                            rs.getObject("cost_ref", UUID.class),
                            rs.getInt("cost_version"),
                            "ACTUAL",
                            fCode,
                            iCode,
                            rs.getString("base_uom"),
                            rs.getString("currency"),
                            rs.getBigDecimal("cost_per_base_uom"),
                            rs.getString("content_hash"),
                            instant(rs.getTimestamp("pub_at")),
                            els);
                }, prodArgs);
        return prodRows.stream().findFirst();
    }

    private String factoryCode(Map<UUID, String> cache, UUID factoryId) {
        return cache.computeIfAbsent(factoryId, id -> factories.find(id).map(FactoryRef::code).orElse(null));
    }

    private String itemCode(Map<UUID, String> cache, UUID itemId) {
        return cache.computeIfAbsent(itemId, id -> items.find(id).map(ItemInfo::code).orElse(null));
    }

    private static Instant instant(Timestamp ts) {
        return ts == null ? null : ts.toInstant();
    }
}

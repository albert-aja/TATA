package com.sms.costing;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.sms.common.web.BusinessRuleException;
import com.sms.common.web.NotFoundException;
import com.sms.costing.CostingDtos.CostDigestReconcileResult;
import com.sms.costing.CostingDtos.CostElementBreakdownDto;
import com.sms.costing.CostingDtos.CostReconciliationAlertDto;
import com.sms.costing.CostingDtos.CostSnapshotDto;
import com.sms.integration.HmacIntegrationAuth;
import com.sms.integration.IntegrationProperties;
import java.math.BigDecimal;
import java.sql.Date;
import java.sql.Timestamp;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.http.ResponseEntity;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.client.RestClient;

/**
 * Ingests immutable PMS manufacturing cost snapshots (ADR-018 / doc 03 §4.9).
 * SMS never calculates manufacturing cost — snapshots are insert-only facts.
 */
@Service
public class CostSnapshotIngestionService {

    private final JdbcTemplate jdbc;
    private final ObjectMapper objectMapper;
    private final IntegrationProperties integrationProperties;
    private final ObjectProvider<MarginRecognitionHook> marginHookProvider;
    private final Clock clock;
    private final RestClient restClient;

    public CostSnapshotIngestionService(JdbcTemplate jdbc,
                                        ObjectMapper objectMapper,
                                        IntegrationProperties integrationProperties,
                                        ObjectProvider<MarginRecognitionHook> marginHookProvider,
                                        Clock clock) {
        this.jdbc = jdbc;
        this.objectMapper = objectMapper;
        this.integrationProperties = integrationProperties;
        this.marginHookProvider = marginHookProvider;
        this.clock = clock;
        SimpleClientHttpRequestFactory rf = new SimpleClientHttpRequestFactory();
        rf.setConnectTimeout(integrationProperties.connectTimeoutMs());
        rf.setReadTimeout(integrationProperties.readTimeoutMs());
        this.restClient = RestClient.builder().requestFactory(rf).build();
    }

    @Transactional
    public UUID ingest(UUID eventId, String eventType, JsonNode payload) {
        List<Map<String, Object>> existing = jdbc.queryForList(
                "select id from mfg_cost_snapshot where event_id = ?", eventId);
        if (!existing.isEmpty()) {
            return (UUID) existing.get(0).get("id");
        }

        UUID sourceCostRef = parseRequiredUuid(payload, "cost_ref");
        String legalEntityRef = textOrNull(payload, "legal_entity_ref");
        String factoryRef = textOrNull(payload, "factory_ref");
        String itemCode = textOrNull(payload, "pms_item_code");
        String gtin = textOrNull(payload, "gtin");
        String baseUom = Optional.ofNullable(textOrNull(payload, "base_uom")).orElse("EA");
        String currency = Optional.ofNullable(textOrNull(payload, "currency")).orElse("IDR");
        String contentHash = requireText(payload, "content_hash");
        String repCurrency = textOrNull(payload, "reporting_currency");
        BigDecimal repCost = decimalOrNull(payload.get("reporting_cost_per_base_uom"));
        String fxRateRef = textOrNull(payload, "fx_rate_ref");
        Instant publishedAt = Optional.ofNullable(parseInstantOrNull(payload, "corrected_at"))
                .orElse(clock.instant());

        String costType;
        String recordKind;
        String scope;
        int version;
        BigDecimal costPerBaseUom;
        BigDecimal qtyBasis = decimalOrNull(payload.get("qty_good"));
        LocalDate effectiveFrom = parseLocalDateOrNull(payload, "effective_from");
        String lotNo = textOrNull(payload, "lot_no");
        Instant manufacturedAt = parseInstantOrNull(payload, "manufactured_at");
        UUID stdRevRef = parseOptionalUuid(payload, "standard_revision_ref");
        Integer supersedesVersion = payload.hasNonNull("supersedes_version")
                ? payload.get("supersedes_version").asInt()
                : null;
        String reasonCode = textOrNull(payload, "reason_code");
        BigDecimal varianceTotal = decimalOrNull(payload.get("variance_total"));

        if ("pms.cost.standard_revision.published".equals(eventType)) {
            costType = "STANDARD";
            recordKind = "REVISION";
            scope = "ITEM";
            version = Math.max(1, payload.path("revision_no").asInt(1));
            costPerBaseUom = decimalRequired(payload.get("total_per_base_uom"), "total_per_base_uom");
        } else if ("pms.cost.production_finalized".equals(eventType)) {
            costType = "ACTUAL";
            recordKind = "FINAL";
            scope = Optional.ofNullable(textOrNull(payload, "scope")).orElse("LOT");
            version = Math.max(1, payload.path("cost_version").asInt(1));
            costPerBaseUom = decimalRequired(payload.get("cost_per_base_uom"), "cost_per_base_uom");
        } else if ("pms.cost.correction_published".equals(eventType)) {
            String targetType = requireText(payload, "target_type");
            costType = "STANDARD_REVISION".equals(targetType) ? "STANDARD" : "ACTUAL";
            recordKind = "CORRECTION";
            scope = "STANDARD".equals(costType)
                    ? "ITEM"
                    : Optional.ofNullable(textOrNull(payload, "scope")).orElse("LOT");
            int fallbackVer = supersedesVersion != null ? supersedesVersion + 1 : 2;
            version = payload.hasNonNull("cost_version")
                    ? payload.get("cost_version").asInt()
                    : payload.path("revision_no").asInt(fallbackVer);
            BigDecimal corrCost = decimalOrNull(payload.get("cost_per_base_uom"));
            if (corrCost == null) {
                corrCost = decimalOrNull(payload.get("total_per_base_uom"));
            }
            if (corrCost == null) {
                corrCost = sumElements(payload.get("elements"));
            }
            costPerBaseUom = corrCost;
        } else {
            throw new BusinessRuleException("Unsupported cost event type: " + eventType);
        }

        // Check sequence gap (n > 1 without n - 1)
        if (version > 1) {
            Integer prevCount = jdbc.queryForObject(
                    "select count(*) from mfg_cost_snapshot where source_cost_ref = ? and cost_version = ?",
                    Integer.class, sourceCostRef, version - 1);
            if (prevCount == null || prevCount == 0) {
                recordAlert(null, sourceCostRef, version - 1, factoryRef,
                        "VERSION_GAP", "Received version " + version + " before version " + (version - 1));
            }
        }

        UUID firstSnapshotId = null;
        JsonNode unitsNode = payload.get("units");
        if ("ACTUAL".equals(costType) && "UNIT".equals(scope) && unitsNode != null && unitsNode.isArray() && !unitsNode.isEmpty()) {
            for (int i = 0; i < unitsNode.size(); i++) {
                JsonNode u = unitsNode.get(i);
                String serialNo = requireText(u, "serial_no");
                BigDecimal unitCost = decimalRequired(u.get("unit_cost"), "unit_cost");
                UUID rowEventId = i == 0 ? eventId : UUID.randomUUID();
                UUID sid = insertSnapshotRow(
                        rowEventId, sourceCostRef, version, costType, recordKind, "UNIT",
                        legalEntityRef, factoryRef, itemCode, gtin, lotNo, serialNo, manufacturedAt,
                        baseUom, currency, unitCost, qtyBasis, repCurrency, repCost, fxRateRef,
                        effectiveFrom, stdRevRef, supersedesVersion, reasonCode, varianceTotal,
                        contentHash, publishedAt, payload.get("elements"));
                if (firstSnapshotId == null) {
                    firstSnapshotId = sid;
                }
            }
        } else {
            firstSnapshotId = insertSnapshotRow(
                    eventId, sourceCostRef, version, costType, recordKind, scope,
                    legalEntityRef, factoryRef, itemCode, gtin, lotNo, null, manufacturedAt,
                    baseUom, currency, costPerBaseUom, qtyBasis, repCurrency, repCost, fxRateRef,
                    effectiveFrom, stdRevRef, supersedesVersion, reasonCode, varianceTotal,
                    contentHash, publishedAt, payload.get("elements"));
        }

        // Auto-resolve any open VERSION_GAP / COST_MISSING alert for this cost ref & version
        jdbc.update("""
                update mfg_cost_reconciliation_alert
                   set status = 'RESOLVED',
                       resolved_at = now()
                 where source_cost_ref = ?
                   and cost_version = ?
                   and status = 'OPEN'
                   and alert_type in ('VERSION_GAP', 'COST_MISSING')""",
                sourceCostRef, version);

        // On ACTUAL final/correction: auto-transition confident opening entries & restate delivered margins
        if ("ACTUAL".equals(costType) && firstSnapshotId != null) {
            autoTransitionOpeningEntries(firstSnapshotId, factoryRef, itemCode, lotNo);
            MarginRecognitionHook hook = marginHookProvider.getIfAvailable();
            if (hook != null) {
                hook.restateForSnapshot(firstSnapshotId,
                        "CORRECTION".equals(recordKind) ? "COST_CORRECTED" : "COST_FINALIZED");
            }
        }

        return firstSnapshotId;
    }

    @Transactional
    public CostDigestReconcileResult reconcileWithPartnerDigest(String partnerCode, String factoryRef, Instant from) {
        if (!integrationProperties.enabled()) {
            throw new BusinessRuleException("Integration is disabled");
        }
        List<Map<String, Object>> partnerRows = jdbc.queryForList(
                "select code, base_url, secret_ref, enabled from integration_partner where upper(code) = upper(?)",
                partnerCode.trim());
        if (partnerRows.isEmpty() || !Boolean.TRUE.equals(partnerRows.get(0).get("enabled"))) {
            throw new NotFoundException("Enabled integration partner not found: " + partnerCode);
        }
        String baseUrl = (String) partnerRows.get(0).get("base_url");
        String secretRef = (String) partnerRows.get(0).get("secret_ref");
        String secret = integrationProperties.resolveSecret(secretRef)
                .orElseThrow(() -> new BusinessRuleException("Missing signing secret for partner"));

        StringBuilder uri = new StringBuilder(baseUrl.replaceAll("/+$", "")).append("/integration/v1/costs/digest");
        List<String> qp = new ArrayList<>();
        if (factoryRef != null && !factoryRef.isBlank()) qp.add("factoryRef=" + factoryRef.trim());
        if (from != null) qp.add("from=" + from.toString());
        if (!qp.isEmpty()) uri.append("?").append(String.join("&", qp));

        long epoch = clock.instant().getEpochSecond();
        String sig = HmacIntegrationAuth.sign(secret, epoch, new byte[0]);
        ResponseEntity<String> resp = restClient.get()
                .uri(uri.toString())
                .header(HmacIntegrationAuth.HEADER_PARTNER, (String) partnerRows.get(0).get("code"))
                .header(HmacIntegrationAuth.HEADER_TIMESTAMP, Long.toString(epoch))
                .header(HmacIntegrationAuth.HEADER_SIGNATURE, sig)
                .retrieve()
                .toEntity(String.class);

        int digestCount = 0;
        int alertsCreated = 0;
        try {
            JsonNode arr = objectMapper.readTree(resp.getBody());
            if (arr != null && arr.isArray()) {
                for (JsonNode entry : arr) {
                    digestCount++;
                    UUID costRef = parseRequiredUuid(entry, "costRef");
                    int remoteVer = entry.path("costVersion").asInt(1);
                    String remoteHash = textOrNull(entry, "contentHash");
                    String remoteFactory = textOrNull(entry, "factoryRef");

                    List<Map<String, Object>> local = jdbc.queryForList("""
                            select cost_version, content_hash
                              from mfg_cost_snapshot
                             where source_cost_ref = ?
                             order by cost_version desc""", costRef);
                    if (local.isEmpty()) {
                        recordAlert(partnerCode, costRef, remoteVer, remoteFactory,
                                "COST_MISSING", "PMS published cost " + costRef + " v" + remoteVer + " is missing in SMS");
                        alertsCreated++;
                    } else {
                        int maxLocalVer = ((Number) local.get(0).get("cost_version")).intValue();
                        if (maxLocalVer < remoteVer) {
                            recordAlert(partnerCode, costRef, remoteVer, remoteFactory,
                                    "COST_VERSION_BEHIND", "Local max version v" + maxLocalVer + " behind remote v" + remoteVer);
                            alertsCreated++;
                        }
                        if (remoteHash != null) {
                            for (Map<String, Object> matched : local) {
                                if (((Number) matched.get("cost_version")).intValue() == remoteVer) {
                                    String localHash = (String) matched.get("content_hash");
                                    if (!remoteHash.equals(localHash)) {
                                        recordAlert(partnerCode, costRef, remoteVer, remoteFactory,
                                                "COST_HASH_MISMATCH",
                                                "Hash mismatch on v" + remoteVer + ": local=" + localHash + " remote=" + remoteHash);
                                        alertsCreated++;
                                    }
                                    break;
                                }
                            }
                        }
                    }
                }
            }
        } catch (Exception e) {
            throw new BusinessRuleException("Failed parsing PMS cost digest response: " + e.getMessage());
        }
        return new CostDigestReconcileResult(digestCount, alertsCreated, listAlerts("OPEN"));
    }

    @Transactional(readOnly = true)
    public List<CostSnapshotDto> listSnapshots(String itemCode, String lotNo, String factoryRef) {
        String normItem = blankToNull(itemCode);
        String normLot = blankToNull(lotNo);
        String normFac = blankToNull(factoryRef);

        return jdbc.query("""
                select *
                  from mfg_cost_snapshot
                 where (? is null or upper(pms_item_code) = upper(?))
                   and (? is null or upper(lot_no) = upper(?))
                   and (? is null or upper(factory_ref) = upper(?))
                 order by published_at desc, cost_version desc
                 limit 150""",
                (rs, rowNum) -> {
                    UUID sid = UUID.fromString(rs.getString("id"));
                    List<CostElementBreakdownDto> elements = jdbc.query("""
                            select cost_element, amount_per_base_uom
                              from mfg_cost_snapshot_element
                             where snapshot_id = ?""",
                            (ers, i) -> new CostElementBreakdownDto(
                                    ers.getString("cost_element"), ers.getBigDecimal("amount_per_base_uom")),
                            sid);
                    return new CostSnapshotDto(
                            sid,
                            UUID.fromString(rs.getString("event_id")),
                            UUID.fromString(rs.getString("source_cost_ref")),
                            rs.getInt("cost_version"),
                            rs.getString("cost_type"),
                            rs.getString("record_kind"),
                            rs.getString("scope"),
                            rs.getString("legal_entity_ref"),
                            rs.getString("factory_ref"),
                            rs.getString("pms_item_code"),
                            rs.getString("gtin"),
                            rs.getString("lot_no"),
                            rs.getString("serial_no"),
                            toInstant(rs.getTimestamp("manufactured_at")),
                            rs.getString("base_uom"),
                            rs.getString("currency").trim(),
                            rs.getBigDecimal("cost_per_base_uom"),
                            rs.getBigDecimal("qty_basis"),
                            toLocalDate(rs.getDate("effective_from")),
                            toUuid(rs.getString("standard_revision_ref")),
                            (Integer) rs.getObject("supersedes_version"),
                            rs.getString("reason_code"),
                            rs.getBigDecimal("variance_total"),
                            rs.getString("content_hash"),
                            toInstant(rs.getTimestamp("published_at")),
                            toInstant(rs.getTimestamp("received_at")),
                            elements);
                },
                normItem, normItem, normLot, normLot, normFac, normFac);
    }

    @Transactional(readOnly = true)
    public List<CostReconciliationAlertDto> listAlerts(String status) {
        String normStatus = blankToNull(status);
        return jdbc.query("""
                select *
                  from mfg_cost_reconciliation_alert
                 where (? is null or status = ?)
                 order by detected_at desc
                 limit 150""",
                (rs, rowNum) -> new CostReconciliationAlertDto(
                        UUID.fromString(rs.getString("id")),
                        rs.getString("partner_code"),
                        toUuid(rs.getString("source_cost_ref")),
                        (Integer) rs.getObject("cost_version"),
                        rs.getString("factory_ref"),
                        rs.getString("alert_type"),
                        rs.getString("details"),
                        rs.getString("status"),
                        toInstant(rs.getTimestamp("detected_at")),
                        toInstant(rs.getTimestamp("resolved_at"))),
                normStatus, normStatus);
    }

    private UUID insertSnapshotRow(UUID eventId,
                                   UUID sourceCostRef,
                                   int costVersion,
                                   String costType,
                                   String recordKind,
                                   String scope,
                                   String legalEntityRef,
                                   String factoryRef,
                                   String itemCode,
                                   String gtin,
                                   String lotNo,
                                   String serialNo,
                                   Instant manufacturedAt,
                                   String baseUom,
                                   String currency,
                                   BigDecimal costPerBaseUom,
                                   BigDecimal qtyBasis,
                                   String repCurrency,
                                   BigDecimal repCost,
                                   String fxRateRef,
                                   LocalDate effectiveFrom,
                                   UUID stdRevRef,
                                   Integer supersedesVersion,
                                   String reasonCode,
                                   BigDecimal varianceTotal,
                                   String contentHash,
                                   Instant publishedAt,
                                   JsonNode elementsNode) {
        UUID snapshotId = UUID.randomUUID();
        int inserted = jdbc.update("""
                insert into mfg_cost_snapshot (
                    id, event_id, source_system, source_cost_ref, cost_version,
                    cost_type, record_kind, scope, legal_entity_ref, factory_ref,
                    pms_item_code, gtin, lot_no, serial_no, manufactured_at,
                    base_uom, currency, cost_per_base_uom, qty_basis,
                    reporting_currency, reporting_cost_per_base_uom, fx_rate_ref,
                    effective_from, standard_revision_ref, supersedes_version,
                    reason_code, variance_total, content_hash, published_at, received_at
                ) values (?, ?, 'PMS', ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, now())
                on conflict (source_cost_ref, cost_version, coalesce(serial_no, '')) do nothing""",
                snapshotId, eventId, sourceCostRef, costVersion,
                costType, recordKind, scope, legalEntityRef, factoryRef,
                itemCode, gtin, lotNo, serialNo,
                manufacturedAt != null ? Timestamp.from(manufacturedAt) : null,
                baseUom, currency, costPerBaseUom, qtyBasis,
                repCurrency, repCost, fxRateRef,
                effectiveFrom != null ? Date.valueOf(effectiveFrom) : null,
                stdRevRef, supersedesVersion, reasonCode, varianceTotal,
                contentHash, Timestamp.from(publishedAt));

        if (inserted == 0) {
            List<Map<String, Object>> existingNatural = jdbc.queryForList("""
                    select id, content_hash
                      from mfg_cost_snapshot
                     where source_cost_ref = ?
                       and cost_version = ?
                       and coalesce(serial_no, '') = coalesce(?, '')""",
                    sourceCostRef, costVersion, serialNo);
            if (!existingNatural.isEmpty()) {
                UUID existingId = (UUID) existingNatural.get(0).get("id");
                String existingHash = (String) existingNatural.get(0).get("content_hash");
                if (existingHash != null && !existingHash.equals(contentHash)) {
                    recordAlert(null, sourceCostRef, costVersion, factoryRef,
                            "COST_HASH_MISMATCH",
                            "Immutable snapshot hash mismatch on duplicate delivery for v"
                                    + costVersion + ": existing=" + existingHash + " incoming=" + contentHash);
                }
                return existingId != null ? existingId : snapshotId;
            }
        }

        if (elementsNode != null && elementsNode.isArray()) {
            for (JsonNode el : elementsNode) {
                String name = textOrNull(el, "element");
                BigDecimal amount = decimalOrNull(el.get("amount_per_base_uom"));
                if (name != null && amount != null) {
                    jdbc.update("""
                            insert into mfg_cost_snapshot_element (id, snapshot_id, cost_element, amount_per_base_uom)
                            values (?, ?, ?, ?)""", UUID.randomUUID(), snapshotId, name, amount);
                }
            }
        }
        return snapshotId;
    }

    private void autoTransitionOpeningEntries(UUID snapshotId, String factoryRef, String itemCode, String lotNo) {
        if (factoryRef == null || itemCode == null || lotNo == null) {
            return;
        }
        List<Map<String, Object>> candidates = jdbc.queryForList("""
                select id, stock_unit_id
                  from opening_cost_entry oce
                 where oce.state = 'APPROVED'
                   and oce.cost_origin = 'MANUFACTURED'
                   and upper(oce.factory_ref) = upper(?)
                   and upper(oce.pms_item_code) = upper(?)
                   and upper(oce.lot_no) = upper(?)
                   and not exists (select 1 from cost_basis_transition cbt where cbt.from_opening_entry_id = oce.id)""",
                factoryRef, itemCode, lotNo);

        for (Map<String, Object> c : candidates) {
            jdbc.update("""
                    insert into cost_basis_transition (
                        id, stock_unit_id, factory_ref, pms_item_code, lot_no,
                        from_opening_entry_id, to_snapshot_id, match_type, reason
                    ) values (?, ?, ?, ?, ?, ?, ?, 'EXACT_AUTO', 'Exact PMS production snapshot match replaced opening estimate')""",
                    UUID.randomUUID(), c.get("stock_unit_id"), factoryRef, itemCode, lotNo,
                    c.get("id"), snapshotId);
        }
    }

    private void recordAlert(String partnerCode,
                             UUID costRef,
                             Integer version,
                             String factoryRef,
                             String alertType,
                             String details) {
        jdbc.update("""
                insert into mfg_cost_reconciliation_alert (
                    id, partner_code, source_cost_ref, cost_version, factory_ref, alert_type, details, status
                ) values (?, ?, ?, ?, ?, ?, ?, 'OPEN')""",
                UUID.randomUUID(), partnerCode, costRef, version, factoryRef, alertType, details);
    }

    private static BigDecimal sumElements(JsonNode elementsNode) {
        BigDecimal total = BigDecimal.ZERO;
        if (elementsNode != null && elementsNode.isArray()) {
            for (JsonNode el : elementsNode) {
                BigDecimal v = decimalOrNull(el.get("amount_per_base_uom"));
                if (v != null) total = total.add(v);
            }
        }
        return total;
    }

    private static BigDecimal decimalRequired(JsonNode n, String field) {
        BigDecimal bd = decimalOrNull(n);
        if (bd == null) throw new BusinessRuleException(field + " is required");
        return bd;
    }

    private static BigDecimal decimalOrNull(JsonNode n) {
        if (n == null || n.isNull() || !n.isNumber()) return null;
        return n.decimalValue();
    }

    private static UUID parseRequiredUuid(JsonNode n, String field) {
        String s = textOrNull(n, field);
        if (s == null) throw new BusinessRuleException(field + " is required");
        return UUID.fromString(s);
    }

    private static UUID parseOptionalUuid(JsonNode n, String field) {
        String s = textOrNull(n, field);
        return s == null ? null : UUID.fromString(s);
    }

    private static Instant parseInstantOrNull(JsonNode n, String field) {
        String s = textOrNull(n, field);
        if (s == null) return null;
        try { return Instant.parse(s); } catch (Exception e) { return null; }
    }

    private static LocalDate parseLocalDateOrNull(JsonNode n, String field) {
        String s = textOrNull(n, field);
        if (s == null) return null;
        try { return LocalDate.parse(s); } catch (Exception e) { return null; }
    }

    private static String requireText(JsonNode n, String field) {
        String s = textOrNull(n, field);
        if (s == null) throw new BusinessRuleException(field + " is required");
        return s;
    }

    private static String textOrNull(JsonNode n, String field) {
        if (n == null) return null;
        JsonNode v = n.get(field);
        return (v == null || v.isNull() || v.asText().isBlank()) ? null : v.asText().trim();
    }

    private static String blankToNull(String s) {
        return s == null || s.isBlank() ? null : s.trim();
    }

    private static UUID toUuid(String raw) {
        return raw == null || raw.isBlank() ? null : UUID.fromString(raw);
    }

    private static Instant toInstant(Timestamp ts) {
        return ts == null ? null : ts.toInstant();
    }

    private static LocalDate toLocalDate(Date d) {
        return d == null ? null : d.toLocalDate();
    }
}

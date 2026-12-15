package com.pms.platform.integration;

import com.pms.platform.audit.AuditService;
import com.pms.platform.audit.AuditablePrincipal;
import com.pms.platform.scope.ScopeGuard;
import com.pms.platform.web.BusinessRuleException;
import com.pms.platform.web.ConflictException;
import com.pms.platform.web.NotFoundException;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.dao.EmptyResultDataAccessException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Org-wide administrative management of integration partners, outbox replay, and shipment reconciliations. */
@Service
@Transactional
class IntegrationAdminService {

    private static final String INTEG_VIEW = "INTEG_VIEW";
    private static final String INTEG_MANAGE = "INTEG_MANAGE";

    private final JdbcTemplate jdbc;
    private final NamedParameterJdbcTemplate named;
    private final ScopeGuard scope;
    private final IntegrationProperties props;
    private final AuditService audit;

    IntegrationAdminService(JdbcTemplate jdbc,
                            NamedParameterJdbcTemplate named,
                            ScopeGuard scope,
                            IntegrationProperties props,
                            AuditService audit) {
        this.jdbc = jdbc;
        this.named = named;
        this.scope = scope;
        this.props = props;
        this.audit = audit;
    }

    @Transactional(readOnly = true)
    List<PartnerResponse> listPartners() {
        requireOrgWide(INTEG_VIEW);
        return jdbc.query("""
                select id, code, type, base_url, enabled, auth_mode, secret_ref, supported_versions, version, created_at
                  from integ.integration_partner
                 order by code""",
                (rs, n) -> mapPartner(rs));
    }

    PartnerResponse createPartner(PartnerRequest req) {
        requireOrgWide(INTEG_MANAGE);
        UUID id = UUID.randomUUID();
        UUID me = currentActor();
        String code = req.code().trim().toUpperCase();
        String type = req.type().trim().toUpperCase();
        String authMode = req.authMode() == null || req.authMode().isBlank() ? "HMAC_SHA256" : req.authMode().trim().toUpperCase();
        String versions = req.supportedVersions() == null || req.supportedVersions().isBlank() ? "v1" : req.supportedVersions().trim();
        try {
            jdbc.update("""
                    insert into integ.integration_partner(id, code, type, base_url, enabled, auth_mode, secret_ref, supported_versions, created_by, updated_by)
                    values (?, ?, ?, ?, ?, ?, ?, ?, ?, ?)""",
                    id, code, type, blankToNull(req.baseUrl()), req.enabled(), authMode, blankToNull(req.secretRef()), versions, me, me);
        } catch (DuplicateKeyException e) {
            throw new ConflictException("Partner code already exists: " + code);
        }
        PartnerResponse created = findPartner(id);
        audit.record("INTEGRATION_PARTNER_CREATED", "integration_partner", id, null, null, created);
        return created;
    }

    PartnerResponse updatePartner(UUID id, PartnerRequest req) {
        requireOrgWide(INTEG_MANAGE);
        PartnerResponse before = findPartner(id);
        if (req.version() == null || req.version() != before.version()) {
            throw new ConflictException("Partner was modified by another user; reload and try again");
        }
        String code = req.code().trim().toUpperCase();
        String type = req.type().trim().toUpperCase();
        String authMode = req.authMode() == null || req.authMode().isBlank() ? "HMAC_SHA256" : req.authMode().trim().toUpperCase();
        String versions = req.supportedVersions() == null || req.supportedVersions().isBlank() ? "v1" : req.supportedVersions().trim();
        try {
            int updated = jdbc.update("""
                    update integ.integration_partner
                       set code = ?, type = ?, base_url = ?, enabled = ?, auth_mode = ?, secret_ref = ?,
                           supported_versions = ?, updated_by = ?, updated_at = now(), version = version + 1
                     where id = ? and version = ?""",
                    code, type, blankToNull(req.baseUrl()), req.enabled(), authMode, blankToNull(req.secretRef()),
                    versions, currentActor(), id, req.version());
            if (updated == 0) {
                throw new ConflictException("Partner was modified concurrently");
            }
        } catch (DuplicateKeyException e) {
            throw new ConflictException("Partner code already exists: " + code);
        }
        PartnerResponse after = findPartner(id);
        audit.record("INTEGRATION_PARTNER_UPDATED", "integration_partner", id, null, before, after);
        return after;
    }

    @Transactional(readOnly = true)
    List<OutboxEventSummary> listOutbox(String status, String eventType, int limit) {
        requireOrgWide(INTEG_VIEW);
        int clamped = Math.max(1, Math.min(200, limit));
        StringBuilder sql = new StringBuilder("""
                select o.id, o.event_id, o.event_type, o.event_version, o.aggregate_type, o.aggregate_id,
                       o.aggregate_version, o.partner_id, p.code as partner_code, o.status, o.attempts,
                       o.next_attempt_at, o.last_error, o.created_at, o.sent_at
                  from integ.outbox_event o
                  left join integ.integration_partner p on p.id = o.partner_id
                 where 1 = 1""");
        MapSqlParameterSource params = new MapSqlParameterSource("limit", clamped);
        if (status != null && !status.isBlank()) {
            String normalized = status.trim().toUpperCase();
            if (!Set.of("PENDING", "SENT", "FAILED", "DEAD").contains(normalized)) {
                throw new BusinessRuleException("Invalid outbox status: " + status);
            }
            sql.append(" and o.status = :status");
            params.addValue("status", normalized);
        }
        if (eventType != null && !eventType.isBlank()) {
            sql.append(" and o.event_type = :eventType");
            params.addValue("eventType", eventType.trim());
        }
        sql.append(" order by o.created_at desc limit :limit");
        return named.query(sql.toString(), params, (rs, n) -> new OutboxEventSummary(
                rs.getObject("id", UUID.class),
                rs.getObject("event_id", UUID.class),
                rs.getString("event_type"),
                rs.getInt("event_version"),
                rs.getString("aggregate_type"),
                rs.getObject("aggregate_id", UUID.class),
                rs.getLong("aggregate_version"),
                rs.getObject("partner_id", UUID.class),
                rs.getString("partner_code"),
                rs.getString("status"),
                rs.getInt("attempts"),
                instant(rs.getTimestamp("next_attempt_at")),
                rs.getString("last_error"),
                instant(rs.getTimestamp("created_at")),
                instant(rs.getTimestamp("sent_at"))));
    }

    OutboxEventSummary replayOutbox(UUID outboxId) {
        requireOrgWide(INTEG_MANAGE);
        String currentStatus;
        try {
            currentStatus = jdbc.queryForObject("select status from integ.outbox_event where id = ? for update", String.class, outboxId);
        } catch (EmptyResultDataAccessException e) {
            throw new NotFoundException("Outbox event not found");
        }
        if (!Set.of("FAILED", "DEAD").contains(currentStatus)) {
            throw new ConflictException("Only FAILED or DEAD outbox events can be replayed (current status: " + currentStatus + ")");
        }
        jdbc.update("""
                update integ.outbox_event
                   set status = 'PENDING', attempts = 0, next_attempt_at = now(), last_error = null
                 where id = ?""", outboxId);
        List<OutboxEventSummary> list = named.query("""
                select o.id, o.event_id, o.event_type, o.event_version, o.aggregate_type, o.aggregate_id,
                       o.aggregate_version, o.partner_id, p.code as partner_code, o.status, o.attempts,
                       o.next_attempt_at, o.last_error, o.created_at, o.sent_at
                  from integ.outbox_event o
                  left join integ.integration_partner p on p.id = o.partner_id
                 where o.id = :id""",
                new MapSqlParameterSource("id", outboxId),
                (rs, n) -> new OutboxEventSummary(
                        rs.getObject("id", UUID.class),
                        rs.getObject("event_id", UUID.class),
                        rs.getString("event_type"),
                        rs.getInt("event_version"),
                        rs.getString("aggregate_type"),
                        rs.getObject("aggregate_id", UUID.class),
                        rs.getLong("aggregate_version"),
                        rs.getObject("partner_id", UUID.class),
                        rs.getString("partner_code"),
                        rs.getString("status"),
                        rs.getInt("attempts"),
                        instant(rs.getTimestamp("next_attempt_at")),
                        rs.getString("last_error"),
                        instant(rs.getTimestamp("created_at")),
                        instant(rs.getTimestamp("sent_at"))));
        OutboxEventSummary refreshed = list.get(0);
        audit.record("OUTBOX_EVENT_REPLAYED", "outbox_event", outboxId, null, null, refreshed);
        return refreshed;
    }

    @Transactional(readOnly = true)
    List<ReconciliationResponse> listReconciliations(String status, int limit) {
        requireOrgWide(INTEG_VIEW);
        int clamped = Math.max(1, Math.min(200, limit));
        StringBuilder sql = new StringBuilder("""
                select id, shipment_id, shipment_no, partner_id, partner_code, external_receipt_id, external_receipt_no,
                       status, variance_summary::text as variance_json, resolution_note, resolved_by, resolved_at, last_event_id, updated_at
                  from integ.shipment_reconciliation
                 where 1 = 1""");
        MapSqlParameterSource params = new MapSqlParameterSource("limit", clamped);
        if (status != null && !status.isBlank()) {
            String normalized = status.trim().toUpperCase();
            if (!Set.of("AWAITING_RECEIPT", "MATCHED", "VARIANCE_OPEN", "ENTITY_MISMATCH", "RESOLVED").contains(normalized)) {
                throw new BusinessRuleException("Invalid reconciliation status: " + status);
            }
            sql.append(" and status = :status");
            params.addValue("status", normalized);
        }
        sql.append(" order by updated_at desc limit :limit");
        return named.query(sql.toString(), params, (rs, n) -> mapRecon(rs));
    }

    ReconciliationResponse resolveReconciliation(UUID reconId, String resolutionNote) {
        requireOrgWide(INTEG_MANAGE);
        ReconciliationResponse before = findRecon(reconId);
        if (!Set.of("VARIANCE_OPEN", "ENTITY_MISMATCH", "AWAITING_RECEIPT").contains(before.status())) {
            throw new ConflictException("Reconciliation in status " + before.status() + " cannot be resolved");
        }
        jdbc.update("""
                update integ.shipment_reconciliation
                   set status = 'RESOLVED', resolution_note = ?, resolved_by = ?, resolved_at = now(), updated_at = now()
                 where id = ?""",
                resolutionNote.trim(), currentActor(), reconId);
        ReconciliationResponse after = findRecon(reconId);
        audit.record("SHIPMENT_RECONCILIATION_RESOLVED", "shipment_reconciliation", reconId, null, before, after);
        return after;
    }

    private PartnerResponse findPartner(UUID id) {
        try {
            return jdbc.queryForObject("""
                    select id, code, type, base_url, enabled, auth_mode, secret_ref, supported_versions, version, created_at
                      from integ.integration_partner where id = ?""",
                    (rs, n) -> mapPartner(rs), id);
        } catch (EmptyResultDataAccessException e) {
            throw new NotFoundException("Integration partner not found");
        }
    }

    private PartnerResponse mapPartner(java.sql.ResultSet rs) throws java.sql.SQLException {
        String secretRef = rs.getString("secret_ref");
        return new PartnerResponse(
                rs.getObject("id", UUID.class),
                rs.getString("code"),
                rs.getString("type"),
                rs.getString("base_url"),
                rs.getBoolean("enabled"),
                rs.getString("auth_mode"),
                secretRef,
                rs.getString("supported_versions"),
                props.resolveSecret(secretRef).isPresent(),
                rs.getLong("version"),
                instant(rs.getTimestamp("created_at")));
    }

    private ReconciliationResponse findRecon(UUID id) {
        try {
            return jdbc.queryForObject("""
                    select id, shipment_id, shipment_no, partner_id, partner_code, external_receipt_id, external_receipt_no,
                           status, variance_summary::text as variance_json, resolution_note, resolved_by, resolved_at, last_event_id, updated_at
                      from integ.shipment_reconciliation where id = ?""",
                    (rs, n) -> mapRecon(rs), id);
        } catch (EmptyResultDataAccessException e) {
            throw new NotFoundException("Shipment reconciliation not found");
        }
    }

    private static ReconciliationResponse mapRecon(java.sql.ResultSet rs) throws java.sql.SQLException {
        return new ReconciliationResponse(
                rs.getObject("id", UUID.class),
                rs.getObject("shipment_id", UUID.class),
                rs.getString("shipment_no"),
                rs.getObject("partner_id", UUID.class),
                rs.getString("partner_code"),
                rs.getObject("external_receipt_id", UUID.class),
                rs.getString("external_receipt_no"),
                rs.getString("status"),
                rs.getString("variance_json"),
                rs.getString("resolution_note"),
                rs.getObject("resolved_by", UUID.class),
                instant(rs.getTimestamp("resolved_at")),
                rs.getObject("last_event_id", UUID.class),
                instant(rs.getTimestamp("updated_at")));
    }

    private void requireOrgWide(String permission) {
        if (!scope.current().isOrgWide(permission)) {
            throw new AccessDeniedException("Org-wide " + permission + " permission is required");
        }
    }

    private static Instant instant(Timestamp ts) {
        return ts == null ? null : ts.toInstant();
    }

    private static String blankToNull(String s) {
        return s == null || s.isBlank() ? null : s.trim();
    }

    private static UUID currentActor() {
        Authentication auth = SecurityContextHolder.getContext().getAuthentication();
        if (auth != null && auth.getPrincipal() instanceof AuditablePrincipal p) {
            return p.auditId();
        }
        throw new AccessDeniedException("Not authenticated");
    }
}

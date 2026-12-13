package com.pms.inventory;

import com.pms.platform.audit.AuditService;
import com.pms.platform.web.BusinessRuleException;
import com.pms.platform.web.NotFoundException;
import java.sql.Timestamp;
import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/**
 * Quality-controlled lot lifecycle transitions (release from QUARANTINE, hold/reject, or expiry extension on re-test).
 * Owns all writes to {@code inv.lot} on behalf of quality decisions without altering stock quantities.
 */
@Service
public class LotStatusService {

    private static final Set<String> ALLOWED_TARGETS = Set.of("AVAILABLE", "QUARANTINE", "REJECTED");

    public record LotStatusChange(UUID lotId, String lotNo, String previousStatus, String newStatus, Instant expiresAt) { }

    private final JdbcTemplate jdbc;
    private final AuditService audit;
    private final Clock clock;

    LotStatusService(JdbcTemplate jdbc, AuditService audit, Clock clock) {
        this.jdbc = jdbc;
        this.audit = audit;
        this.clock = clock;
    }

    @Transactional(propagation = Propagation.MANDATORY)
    public LotStatusChange transitionStatus(UUID lotId, UUID factoryId, String targetStatus,
                                            String sourceDocType, UUID sourceDocId, String reason) {
        String normalized = targetStatus == null ? "" : targetStatus.trim().toUpperCase(Locale.ROOT);
        if (!ALLOWED_TARGETS.contains(normalized)) {
            throw new BusinessRuleException("Unsupported target lot status: " + targetStatus);
        }
        Map<String, Object> lot = lockLot(lotId);
        String lotNo = (String) lot.get("lot_no");
        String previous = (String) lot.get("status");
        Timestamp expTs = (Timestamp) lot.get("expires_at");
        Instant expiresAt = expTs == null ? null : expTs.toInstant();

        if ("EXPIRED".equals(previous) && "AVAILABLE".equals(normalized)) {
            throw new BusinessRuleException("LOT_EXPIRED",
                    "Expired lot " + lotNo + " cannot be released to AVAILABLE without extending its expiry date");
        }
        if (!previous.equals(normalized)) {
            jdbc.update("update inv.lot set status = ?, updated_at = now() where id = ?", normalized, lotId);
            audit.record("LOT_STATUS_CHANGED", "lot", lotId, factoryId,
                    Map.of("lotNo", lotNo, "status", previous),
                    Map.of("lotNo", lotNo, "status", normalized, "sourceDocType", sourceDocType, "sourceDocId", sourceDocId,
                            "reason", reason == null ? "" : reason));
        }
        return new LotStatusChange(lotId, lotNo, previous, normalized, expiresAt);
    }

    @Transactional(propagation = Propagation.MANDATORY)
    public LotStatusChange extendExpiry(UUID lotId, UUID factoryId, Instant newExpiresAt,
                                        String sourceDocType, UUID sourceDocId, String reason) {
        if (newExpiresAt == null || !newExpiresAt.isAfter(clock.instant())) {
            throw new BusinessRuleException("New expiry date must be in the future");
        }
        if (reason == null || reason.isBlank()) {
            throw new BusinessRuleException("A reason is required to extend lot expiry");
        }
        Map<String, Object> lot = lockLot(lotId);
        String lotNo = (String) lot.get("lot_no");
        String previous = (String) lot.get("status");
        Timestamp oldExpTs = (Timestamp) lot.get("expires_at");
        Instant oldExpiresAt = oldExpTs == null ? null : oldExpTs.toInstant();
        String nextStatus = ("EXPIRED".equals(previous) || "QUARANTINE".equals(previous)) ? "AVAILABLE" : previous;

        jdbc.update("update inv.lot set expires_at = ?, status = ?, updated_at = now() where id = ?",
                Timestamp.from(newExpiresAt), nextStatus, lotId);
        audit.record("LOT_EXPIRY_EXTENDED", "lot", lotId, factoryId,
                Map.of("lotNo", lotNo, "status", previous, "expiresAt", oldExpiresAt == null ? "" : oldExpiresAt.toString()),
                Map.of("lotNo", lotNo, "status", nextStatus, "expiresAt", newExpiresAt.toString(),
                        "sourceDocType", sourceDocType, "sourceDocId", sourceDocId, "reason", reason.trim()));
        return new LotStatusChange(lotId, lotNo, previous, nextStatus, newExpiresAt);
    }

    private Map<String, Object> lockLot(UUID lotId) {
        List<Map<String, Object>> rows = jdbc.queryForList(
                "select id, lot_no, status, expires_at from inv.lot where id = ? for update", lotId);
        if (rows.isEmpty()) {
            throw new NotFoundException("Lot not found");
        }
        return rows.get(0);
    }
}

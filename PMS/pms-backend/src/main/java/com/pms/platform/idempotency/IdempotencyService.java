package com.pms.platform.idempotency;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.pms.platform.audit.AuditablePrincipal;
import com.pms.platform.web.ConflictException;
import java.sql.Timestamp;
import java.time.Clock;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.UUID;
import java.util.function.Function;
import java.util.function.Supplier;
import org.springframework.http.ResponseEntity;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Central idempotency service backed by {@code platform.idempotency_key} and transaction-scoped
 * advisory locks (doc 08 §1.2, §1.5). Must be called inside the same transaction as the business write.
 */
@Service
public class IdempotencyService {

    public static final String HEADER_REPLAYED = "Idempotency-Replayed";
    static final int RETENTION_DAYS = 90;
    private static final UUID SYSTEM_PRINCIPAL = new UUID(0L, 0L);

    private final JdbcTemplate jdbc;
    private final ObjectMapper mapper;
    private final Clock clock;

    public IdempotencyService(JdbcTemplate jdbc, ObjectMapper mapper, Clock clock) {
        this.jdbc = jdbc;
        this.mapper = mapper;
        this.clock = clock;
    }

    @Transactional
    public <T> ResponseEntity<T> execute(
            String operation,
            UUID key,
            Object requestPayload,
            int successStatus,
            String resourceType,
            Function<T, UUID> resourceIdFn,
            Class<T> responseType,
            Supplier<T> action) {
        if (key == null) {
            T result = action.get();
            return ResponseEntity.status(successStatus).body(result);
        }
        Idempotency.lock(jdbc, operation, key);
        UUID principalId = currentPrincipalId();
        String fingerprint = RequestFingerprint.sha256(mapper, operation, principalId, requestPayload);

        StoredRecord existing = find(operation, key);
        if (existing != null) {
            if (!existing.principalId().equals(principalId) || !existing.fingerprint().equals(fingerprint)) {
                throw new ConflictException("IDEMPOTENCY_KEY_REUSED",
                        "Idempotency-Key was already used for a different request");
            }
            T body = deserialize(existing.responseBody(), responseType);
            return ResponseEntity.status(existing.responseStatus())
                    .header(HEADER_REPLAYED, "true")
                    .body(body);
        }

        T result = action.get();
        UUID resourceId = resourceIdFn != null && result != null ? resourceIdFn.apply(result) : null;
        insert(operation, key, principalId, fingerprint, successStatus, serialize(result), resourceType, resourceId);
        return ResponseEntity.status(successStatus).body(result);
    }

    /**
     * Checks or records full-payload fingerprint for document-bound operations that already keep
     * a per-document {@code command_id} column (doc 08 §1.6 step 3).
     *
     * @return true if this key was already recorded with a matching principal and fingerprint
     */
    @Transactional
    public boolean checkOrRecordFingerprint(
            String operation,
            UUID key,
            Object requestPayload,
            String resourceType,
            UUID resourceId,
            int successStatus,
            Object responseBody) {
        if (key == null) {
            return false;
        }
        Idempotency.lock(jdbc, operation, key);
        UUID principalId = currentPrincipalId();
        String fingerprint = RequestFingerprint.sha256(mapper, operation, principalId, requestPayload);

        StoredRecord existing = find(operation, key);
        if (existing != null) {
            if (!existing.principalId().equals(principalId) || !existing.fingerprint().equals(fingerprint)) {
                throw new ConflictException("IDEMPOTENCY_KEY_REUSED",
                        "Idempotency-Key was already used for a different request");
            }
            return true;
        }

        insert(operation, key, principalId, fingerprint, successStatus, serialize(responseBody), resourceType, resourceId);
        return false;
    }

    @Transactional
    public int purgeExpired() {
        return jdbc.update("delete from platform.idempotency_key where expires_at <= ?",
                Timestamp.from(Instant.now(clock)));
    }

    private StoredRecord find(String operation, UUID key) {
        List<StoredRecord> rows = jdbc.query(
                """
                select principal_id, fingerprint, response_status, response_body::text
                  from platform.idempotency_key
                 where operation = ? and idem_key = ?
                """,
                (rs, n) -> new StoredRecord(
                        UUID.fromString(rs.getString("principal_id")),
                        rs.getString("fingerprint").trim(),
                        rs.getInt("response_status"),
                        rs.getString("response_body")),
                operation, key);
        return rows.isEmpty() ? null : rows.get(0);
    }

    private void insert(String operation, UUID key, UUID principalId, String fingerprint,
                        int status, String responseJson, String resourceType, UUID resourceId) {
        Instant now = Instant.now(clock);
        Instant expiresAt = now.plus(RETENTION_DAYS, ChronoUnit.DAYS);
        jdbc.update(
                """
                insert into platform.idempotency_key
                    (id, operation, idem_key, principal_id, fingerprint, response_status, response_body,
                     resource_type, resource_id, created_at, expires_at)
                values (?, ?, ?, ?, ?, ?, cast(? as jsonb), ?, ?, ?, ?)
                """,
                UUID.randomUUID(), operation, key, principalId, fingerprint, status, responseJson,
                resourceType, resourceId, Timestamp.from(now), Timestamp.from(expiresAt));
    }

    private String serialize(Object body) {
        if (body == null) {
            return null;
        }
        try {
            return mapper.writeValueAsString(body);
        } catch (JsonProcessingException e) {
            throw new IllegalStateException("Failed to serialize idempotent response", e);
        }
    }

    private <T> T deserialize(String json, Class<T> type) {
        if (json == null || type == Void.class) {
            return null;
        }
        try {
            return mapper.readValue(json, type);
        } catch (JsonProcessingException e) {
            throw new IllegalStateException("Failed to deserialize stored idempotent response", e);
        }
    }

    private static UUID currentPrincipalId() {
        Authentication auth = SecurityContextHolder.getContext().getAuthentication();
        if (auth != null && auth.getPrincipal() instanceof AuditablePrincipal p && p.auditId() != null) {
            return p.auditId();
        }
        return SYSTEM_PRINCIPAL;
    }

    record StoredRecord(UUID principalId, String fingerprint, int responseStatus, String responseBody) {}
}

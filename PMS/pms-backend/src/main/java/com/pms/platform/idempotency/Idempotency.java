package com.pms.platform.idempotency;

import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;

/** Serializes concurrent requests that carry the same Idempotency-Key, so the second one sees the first one's committed result. */
public final class Idempotency {

    private Idempotency() { }

    /** Transaction-scoped advisory lock keyed by endpoint + key; released automatically at commit or rollback. */
    public static void lock(JdbcTemplate jdbc, String endpoint, UUID key) {
        jdbc.query("select pg_advisory_xact_lock(hashtextextended(?, 0))", rs -> { }, endpoint + ":" + key);
    }
}

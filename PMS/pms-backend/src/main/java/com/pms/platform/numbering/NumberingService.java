package com.pms.platform.numbering;

import java.time.Clock;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/**
 * Issues business document numbers {DOC}/{SCOPE_CODE}/{MM}/{YYYY}/{NNNN}.
 * The month is part of the number; the running count is per (scope, docType, year) and restarts each January.
 * The date is taken in the given time zone (the factory's), not UTC, so documents near local midnight get the right month/year.
 * The increment joins the caller's transaction, so a rollback gives the number back (no gaps from failures).
 */
@Service
public class NumberingService {

    private static final String UPSERT = """
            insert into platform.document_counter(scope_id, doc_type, year, last_value)
            values (?, ?, ?, 1)
            on conflict (scope_id, doc_type, year)
            do update set last_value = platform.document_counter.last_value + 1
            returning last_value""";

    private final JdbcTemplate jdbc;
    private final Clock clock;

    public NumberingService(JdbcTemplate jdbc, Clock clock) {
        this.jdbc = jdbc;
        this.clock = clock;
    }

    @Transactional(propagation = Propagation.MANDATORY)
    public String next(UUID scopeId, String scopeCode, String docType, ZoneId zone) {
        LocalDate today = LocalDate.now(clock.withZone(zone));
        Long n = jdbc.queryForObject(UPSERT, Long.class, scopeId, docType, today.getYear());
        return String.format("%s/%s/%02d/%d/%04d", docType, scopeCode, today.getMonthValue(), today.getYear(), n);
    }
}

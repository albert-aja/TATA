package com.pms.platform.idempotency;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;
import com.pms.platform.web.ConflictException;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;
import org.springframework.http.ResponseEntity;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;

class IdempotencyServiceUnitTest {

    record DummyRes(UUID id, String status) {}

    private final ObjectMapper mapper = new ObjectMapper().registerModule(new JavaTimeModule());
    private final Clock clock = Clock.fixed(Instant.parse("2026-12-16T12:00:00Z"), ZoneOffset.UTC);

    @Test
    @SuppressWarnings("unchecked")
    void replaysStoredStatusAndBodyWithReplayedHeader() throws Exception {
        JdbcTemplate jdbc = mock(JdbcTemplate.class);
        UUID key = UUID.randomUUID();
        UUID principal = new UUID(0L, 0L);
        Map<String, Object> req = Map.of("id", "abc");
        String fp = RequestFingerprint.sha256(mapper, "adjustment.create", principal, req);
        String storedJson = mapper.writeValueAsString(new DummyRes(UUID.fromString("11111111-1111-1111-1111-111111111111"), "DRAFT"));

        when(jdbc.query(anyString(), any(RowMapper.class), any(), any()))
                .thenReturn(List.of(new IdempotencyService.StoredRecord(principal, fp, 201, storedJson)));

        IdempotencyService svc = new IdempotencyService(jdbc, mapper, clock);
        AtomicInteger calls = new AtomicInteger();

        ResponseEntity<DummyRes> res = svc.execute(
                "adjustment.create", key, req, 201, "adjustment", DummyRes::id, DummyRes.class,
                () -> {
                    calls.incrementAndGet();
                    return new DummyRes(UUID.randomUUID(), "NEW");
                });

        assertThat(calls.get()).isZero();
        assertThat(res.getStatusCode().value()).isEqualTo(201);
        assertThat(res.getHeaders().getFirst(IdempotencyService.HEADER_REPLAYED)).isEqualTo("true");
        assertThat(res.getBody()).isNotNull();
        assertThat(res.getBody().status()).isEqualTo("DRAFT");
    }

    @Test
    @SuppressWarnings("unchecked")
    void throws409IdempotencyKeyReusedOnPayloadMismatch() {
        JdbcTemplate jdbc = mock(JdbcTemplate.class);
        UUID key = UUID.randomUUID();
        UUID principal = new UUID(0L, 0L);
        String fp = RequestFingerprint.sha256(mapper, "adjustment.approve", principal, Map.of("note", "one"));

        when(jdbc.query(anyString(), any(RowMapper.class), any(), any()))
                .thenReturn(List.of(new IdempotencyService.StoredRecord(principal, fp, 200, "{}")));

        IdempotencyService svc = new IdempotencyService(jdbc, mapper, clock);

        assertThatThrownBy(() -> svc.execute(
                "adjustment.approve", key, Map.of("note", "two"), 200, "adjustment",
                DummyRes::id, DummyRes.class, () -> new DummyRes(UUID.randomUUID(), "POSTED")))
                .isInstanceOf(ConflictException.class)
                .satisfies(ex -> assertThat(((ConflictException) ex).code()).isEqualTo("IDEMPOTENCY_KEY_REUSED"));
    }

    @Test
    void executesWithoutRecordingWhenKeyIsNull() {
        JdbcTemplate jdbc = mock(JdbcTemplate.class);
        IdempotencyService svc = new IdempotencyService(jdbc, mapper, clock);
        UUID id = UUID.randomUUID();

        ResponseEntity<DummyRes> res = svc.execute(
                "adjustment.create", null, Map.of(), 201, "adjustment",
                DummyRes::id, DummyRes.class, () -> new DummyRes(id, "DRAFT"));

        assertThat(res.getStatusCode().value()).isEqualTo(201);
        assertThat(res.getHeaders().getFirst(IdempotencyService.HEADER_REPLAYED)).isNull();
        verify(jdbc, never()).update(anyString(), any(Object[].class));
    }
}

package com.pms.inventory;

import java.util.Optional;
import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@Transactional(readOnly = true)
class LotQueryService implements LotQuery {

    private final JdbcTemplate jdbc;

    LotQueryService(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    public Optional<LotInfo> find(UUID lotId) {
        return jdbc.query("select id, item_id, lot_no, expires_at, status from inv.lot where id = ?",
                (rs, n) -> new LotInfo(
                        rs.getObject("id", UUID.class),
                        rs.getObject("item_id", UUID.class),
                        rs.getString("lot_no"),
                        rs.getTimestamp("expires_at") == null ? null : rs.getTimestamp("expires_at").toInstant(),
                        rs.getString("status")),
                lotId).stream().findFirst();
    }
}

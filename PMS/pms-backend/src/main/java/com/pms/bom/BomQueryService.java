package com.pms.bom;

import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@Transactional(readOnly = true)
class BomQueryService implements BomQuery {

    private final JdbcTemplate jdbc;

    BomQueryService(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    public Optional<ApprovedBom> currentApproved(UUID itemId) {
        return jdbc.query("""
                select b.id bom_id, v.id version_id, v.version_no, v.base_qty, v.base_uom, v.yield_pct
                  from bom.bom b join bom.bom_version v on v.id = b.current_version_id and v.status = 'APPROVED'
                 where b.item_id = ?""", (rs, n) -> {
                    UUID versionId = rs.getObject("version_id", UUID.class);
                    List<Line> lines = jdbc.query("""
                            select line_no, component_item_id, qty_per_base, uom, scrap_pct, issue_method, is_optional
                              from bom.bom_line where bom_version_id = ? order by line_no""",
                            (r, i) -> new Line(r.getInt("line_no"), r.getObject("component_item_id", UUID.class), r.getBigDecimal("qty_per_base"), r.getString("uom"),
                                    r.getBigDecimal("scrap_pct"), r.getString("issue_method"), r.getBoolean("is_optional")), versionId);
                    return new ApprovedBom(rs.getObject("bom_id", UUID.class), versionId, rs.getInt("version_no"), rs.getBigDecimal("base_qty"),
                            rs.getString("base_uom"), rs.getBigDecimal("yield_pct"), lines);
                }, itemId).stream().findFirst();
    }
}

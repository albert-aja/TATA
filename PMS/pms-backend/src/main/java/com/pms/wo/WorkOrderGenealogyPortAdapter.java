package com.pms.wo;

import com.pms.platform.trace.ProductionGenealogyPort;
import java.util.Collection;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@Transactional(readOnly = true)
class WorkOrderGenealogyPortAdapter implements ProductionGenealogyPort {

    private final NamedParameterJdbcTemplate named;

    WorkOrderGenealogyPortAdapter(NamedParameterJdbcTemplate named) {
        this.named = named;
    }

    @Override
    public List<DownstreamWoLot> traceDownstreamFromLots(Collection<UUID> componentLotIds, Set<UUID> visibleFactories) {
        if (componentLotIds == null || componentLotIds.isEmpty() || visibleFactories == null || visibleFactories.isEmpty()) {
            return List.of();
        }
        return named.query("""
                select distinct w.factory_id, w.id as wo_id, w.no as wo_no,
                       coalesce(m_out.item_id, w.item_id) as output_item_id,
                       m_out.lot_id as output_lot_id,
                       m_out.lot_no as output_lot_no,
                       coalesce(m_out.qty_base, 0) as output_qty
                  from wo.wo_movement m_in
                  join wo.work_order w on w.id = m_in.wo_id
                  left join wo.wo_movement m_out on m_out.wo_id = w.id and m_out.kind = 'OUTPUT'
                 where m_in.kind in ('ISSUE', 'CONSUME')
                   and m_in.lot_id in (:lotIds)
                   and w.factory_id in (:factories)
                 order by w.no, m_out.lot_no""",
                new MapSqlParameterSource("lotIds", componentLotIds).addValue("factories", visibleFactories),
                (rs, n) -> new DownstreamWoLot(
                        rs.getObject("factory_id", UUID.class),
                        rs.getObject("wo_id", UUID.class),
                        rs.getString("wo_no"),
                        rs.getObject("output_item_id", UUID.class),
                        rs.getObject("output_lot_id", UUID.class),
                        rs.getString("output_lot_no"),
                        rs.getBigDecimal("output_qty")));
    }
}

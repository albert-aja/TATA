package com.pms.procurement;

import com.pms.platform.events.QcInspectionCompletedEvent;
import org.springframework.context.event.EventListener;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

/** Updates proc.goods_receipt_line.qc_status when an incoming QC inspection finishes. */
@Component
class GoodsReceiptQcListener {

    private final JdbcTemplate jdbc;

    GoodsReceiptQcListener(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    @EventListener
    void onQcCompleted(QcInspectionCompletedEvent ev) {
        if ("RECEIPT_LINE".equals(ev.subjectType()) && ev.subjectId() != null) {
            jdbc.update("update proc.goods_receipt_line set qc_status = ? where id = ?", ev.status(), ev.subjectId());
        }
    }
}

package com.pms.procurement;

import com.pms.platform.audit.BaseEntity;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Table;
import java.time.Instant;
import java.util.UUID;
import lombok.Getter;
import lombok.Setter;

/** Goods receipt header; lines live in proc.goods_receipt_line and are read/written with SQL. */
@Entity
@Table(schema = "proc", name = "goods_receipt")
@Getter
@Setter
class GoodsReceipt extends BaseEntity {
    @Column(nullable = false, length = 60) private String no;
    @Column(nullable = false) private UUID factoryId;
    @Column(nullable = false) private UUID warehouseId;
    private UUID poId;
    @Column(nullable = false) private UUID supplierId;
    @Enumerated(EnumType.STRING) @Column(nullable = false, length = 10) private GoodsReceiptStatus status = GoodsReceiptStatus.DRAFT;
    @Column(length = 60) private String deliveryNoteNo;
    private UUID postedBy;
    private Instant postedAt;
    private UUID commandId;
    private UUID postCommandId;
}

package com.pms.procurement;

import com.pms.platform.audit.BaseEntity;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Table;
import java.time.Instant;
import java.time.LocalDate;
import java.util.UUID;
import lombok.Getter;
import lombok.Setter;

/** Purchase order header; lines live in proc.purchase_order_line and are read/written with SQL. */
@Entity
@Table(schema = "proc", name = "purchase_order")
@Getter
@Setter
class PurchaseOrder extends BaseEntity {
    @Column(nullable = false, length = 60) private String no;
    @Column(nullable = false) private UUID factoryId;
    @Column(nullable = false) private UUID supplierId;
    @Enumerated(EnumType.STRING) @Column(nullable = false, length = 12) private PurchaseOrderStatus status = PurchaseOrderStatus.DRAFT;
    @Column(length = 3) private String currency;
    private LocalDate expectedDate;
    @Column(length = 300) private String note;
    private UUID submittedBy;
    private UUID approvedBy;
    private Instant decidedAt;
    @Column(length = 300) private String decisionNote;
    private UUID commandId;
}

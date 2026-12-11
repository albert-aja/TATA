package com.pms.inventory;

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

/** Stock adjustment header; its lines live in inv.adjustment_line and are read/written with SQL. */
@Entity
@Table(schema = "inv", name = "adjustment")
@Getter
@Setter
class Adjustment extends BaseEntity {
    @Column(nullable = false, length = 60) private String no;
    @Column(nullable = false) private UUID factoryId;
    @Column(nullable = false) private UUID warehouseId;
    @Column(nullable = false, length = 300) private String reason;
    @Enumerated(EnumType.STRING) @Column(nullable = false, length = 12) private AdjustmentStatus status = AdjustmentStatus.DRAFT;
    private UUID submittedBy;
    private UUID approvedBy;
    private Instant decidedAt;
    @Column(length = 300) private String decisionNote;
}

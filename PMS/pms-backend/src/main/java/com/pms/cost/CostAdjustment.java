package com.pms.cost;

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
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

@Entity
@Table(schema = "cost", name = "cost_adjustment")
@Getter
@Setter
class CostAdjustment extends BaseEntity {
    @Column(nullable = false)
    private UUID productionCostId;

    @Column(nullable = false)
    private UUID factoryId;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 15)
    private CostAdjustmentStatus status = CostAdjustmentStatus.DRAFT;

    @Column(nullable = false, length = 40)
    private String reasonCode;

    @Column(nullable = false, length = 500)
    private String reasonText;

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(nullable = false, columnDefinition = "jsonb")
    private String elementDeltas = "{}";

    private UUID preparedBy;
    private Instant submittedAt;
    private UUID approvedBy;
    private Instant approvedAt;

    @Column(length = 500)
    private String rejectionReason;

    private UUID resultingProductionCostId;
    private Integer resultingCostVersion;
}

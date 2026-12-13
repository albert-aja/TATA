package com.pms.cost;

import com.pms.platform.audit.BaseEntity;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Table;
import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.UUID;
import lombok.Getter;
import lombok.Setter;

@Entity
@Table(schema = "cost", name = "overhead_allocation_rule")
@Getter
@Setter
class OverheadAllocationRule extends BaseEntity {
    @Column(nullable = false)
    private UUID poolId;

    @Column(nullable = false)
    private int ruleNo;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 25)
    private OverheadAllocationBasis allocationBasis;

    @Column(nullable = false, precision = 18, scale = 6)
    private BigDecimal ratePerBasisUnit;

    @Column(nullable = false, columnDefinition = "char(3)", length = 3)
    private String currency = "IDR";

    @Column(nullable = false)
    private LocalDate effectiveFrom;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 15)
    private CostLifecycleStatus status = CostLifecycleStatus.DRAFT;

    @Column(length = 64)
    private String contentHash;

    private UUID preparedBy;
    private Instant submittedAt;
    private UUID approvedBy;
    private Instant approvedAt;

    @Column(length = 500)
    private String rejectionReason;
}

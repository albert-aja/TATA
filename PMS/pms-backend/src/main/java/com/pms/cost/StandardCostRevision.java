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
@Table(schema = "cost", name = "standard_cost_revision")
@Getter
@Setter
class StandardCostRevision extends BaseEntity {
    @Column(nullable = false)
    private UUID seriesId;

    @Column(nullable = false)
    private int revisionNo;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 15)
    private CostLifecycleStatus status = CostLifecycleStatus.DRAFT;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 15)
    private StandardRevisionKind kind = StandardRevisionKind.REVISION;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 15)
    private CostingBasis costingBasis = CostingBasis.MANUFACTURED;

    private UUID correctsRevisionId;

    @Column(length = 500)
    private String reason;

    @Column(nullable = false)
    private LocalDate effectiveFrom;

    private UUID bomVersionId;
    private UUID routingVersionId;

    @Column(nullable = false, precision = 18, scale = 4)
    private BigDecimal lotSizeBasis = BigDecimal.ONE;

    @Column(nullable = false, precision = 18, scale = 6)
    private BigDecimal totalPerBaseUom = BigDecimal.ZERO;

    @Column(columnDefinition = "char(3)", length = 3)
    private String reportingCurrency;

    @Column(precision = 18, scale = 6)
    private BigDecimal reportingAmount;

    @Column(length = 60)
    private String fxRateRef;

    @Column(length = 64)
    private String contentHash;

    private UUID preparedBy;
    private Instant submittedAt;
    private UUID approvedBy;
    private Instant approvedAt;
    private Instant publishedAt;

    @Column(length = 500)
    private String rejectionReason;
}

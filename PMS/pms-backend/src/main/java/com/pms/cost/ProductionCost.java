package com.pms.cost;

import com.pms.platform.audit.BaseEntity;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Table;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;
import lombok.Getter;
import lombok.Setter;

@Entity
@Table(schema = "cost", name = "production_cost")
@Getter
@Setter
class ProductionCost extends BaseEntity {
    @Column(nullable = false)
    private UUID woId;

    @Column(nullable = false, length = 40)
    private String woNo;

    @Column(nullable = false)
    private UUID factoryId;

    @Column(nullable = false)
    private UUID legalEntityId;

    @Column(nullable = false)
    private UUID itemId;

    private UUID lotId;

    @Column(length = 60)
    private String lotNo;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 10)
    private ProductionCostScope scope = ProductionCostScope.LOT;

    @Column(nullable = false, precision = 18, scale = 4)
    private BigDecimal qtyGood = BigDecimal.ZERO;

    @Column(nullable = false, length = 10)
    private String baseUom;

    @Column(nullable = false, columnDefinition = "char(3)", length = 3)
    private String currency = "IDR";

    @Column(columnDefinition = "char(3)", length = 3)
    private String reportingCurrency;

    @Column(precision = 18, scale = 6)
    private BigDecimal reportingAmount;

    @Column(length = 60)
    private String fxRateRef;

    private UUID standardRevisionId;

    @Column(nullable = false)
    private int costVersion = 1;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 15)
    private ProductionCostStatus status = ProductionCostStatus.PROVISIONAL;

    private UUID supersedesId;
    private UUID adjustmentId;

    @Column(nullable = false, precision = 18, scale = 6)
    private BigDecimal totalAmount = BigDecimal.ZERO;

    @Column(nullable = false, precision = 18, scale = 6)
    private BigDecimal costPerBaseUom = BigDecimal.ZERO;

    @Column(length = 64)
    private String contentHash;

    private Instant manufacturedAt;
    private Instant finalizedAt;
    private UUID finalizedBy;
    private Instant publishedAt;
}

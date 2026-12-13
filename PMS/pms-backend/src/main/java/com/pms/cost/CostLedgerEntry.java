package com.pms.cost;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;
import lombok.Getter;
import lombok.Setter;

@Entity
@Table(schema = "cost", name = "cost_ledger")
@Getter
@Setter
class CostLedgerEntry {
    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    private UUID id;

    @Column(nullable = false)
    private Instant occurredAt = Instant.now();

    @Column(nullable = false)
    private UUID factoryId;

    @Column(nullable = false)
    private UUID legalEntityId;

    @Column(nullable = false)
    private UUID itemId;

    private UUID lotId;
    private UUID movementLedgerId;
    private UUID woId;

    @Column(length = 120)
    private String sourceRef;

    @Column(nullable = false, precision = 18, scale = 6)
    private BigDecimal qty;

    @Column(nullable = false, precision = 18, scale = 6)
    private BigDecimal unitCost;

    @Column(nullable = false, precision = 18, scale = 6)
    private BigDecimal amount;

    @Column(nullable = false, columnDefinition = "char(3)", length = 3)
    private String currency = "IDR";

    @Column(columnDefinition = "char(3)", length = 3)
    private String reportingCurrency;

    @Column(precision = 18, scale = 6)
    private BigDecimal reportingAmount;

    @Column(length = 60)
    private String fxRateRef;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 15)
    private ActualCostElement costElement;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 10)
    private InventoryCostState inventoryState;

    private UUID costRateId;
    private UUID overheadAllocationRuleId;

    @Column(length = 300)
    private String note;

    private UUID createdBy;
}

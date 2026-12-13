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
import java.util.UUID;
import lombok.Getter;
import lombok.Setter;

@Entity
@Table(schema = "cost", name = "standard_cost_element")
@Getter
@Setter
class StandardCostElement {
    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    private UUID id;

    @Column(nullable = false)
    private UUID revisionId;

    @Column(nullable = false)
    private int lineNo;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 15)
    private CostElementType costElement;

    private UUID componentItemId;

    @Column(length = 120)
    private String rtgOperationRef;

    private UUID costRateId;
    private UUID overheadAllocationRuleId;

    @Column(nullable = false, precision = 18, scale = 6)
    private BigDecimal qtyPerBase;

    @Column(nullable = false, precision = 18, scale = 6)
    private BigDecimal unitPriceOrRate;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 25)
    private CostPriceSource priceSource;

    @Column(nullable = false, precision = 18, scale = 6)
    private BigDecimal amountPerBaseUom;
}

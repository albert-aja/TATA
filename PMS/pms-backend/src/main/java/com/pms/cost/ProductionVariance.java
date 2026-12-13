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
@Table(schema = "cost", name = "production_variance")
@Getter
@Setter
class ProductionVariance {
    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    private UUID id;

    @Column(nullable = false)
    private UUID productionCostId;

    @Column(nullable = false)
    private UUID standardRevisionId;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 15)
    private ActualCostElement costElement;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 30)
    private VarianceType varianceType;

    @Column(nullable = false, precision = 18, scale = 6)
    private BigDecimal standardAmount;

    @Column(nullable = false, precision = 18, scale = 6)
    private BigDecimal actualAmount;

    @Column(nullable = false, precision = 18, scale = 6)
    private BigDecimal varianceAmount;

    @Column(nullable = false)
    private boolean favourable;
}

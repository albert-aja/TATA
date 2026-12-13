package com.pms.cost;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.math.BigDecimal;
import java.util.UUID;
import lombok.Getter;
import lombok.Setter;

@Entity
@Table(schema = "cost", name = "production_cost_unit")
@Getter
@Setter
class ProductionCostUnit {
    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    private UUID id;

    @Column(nullable = false)
    private UUID productionCostId;

    @Column(nullable = false, length = 100)
    private String serialNo;

    @Column(nullable = false, precision = 18, scale = 6)
    private BigDecimal unitCost;
}

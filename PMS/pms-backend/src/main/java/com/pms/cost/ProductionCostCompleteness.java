package com.pms.cost;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.Instant;
import java.util.UUID;
import lombok.Getter;
import lombok.Setter;

@Entity
@Table(schema = "cost", name = "production_cost_completeness")
@Getter
@Setter
class ProductionCostCompleteness {
    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    private UUID id;

    @Column(nullable = false)
    private UUID productionCostId;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 30)
    private CompletenessComponent component;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 15)
    private CompletenessState state = CompletenessState.PENDING;

    private UUID waivedBy;

    @Column(length = 500)
    private String waiveReason;

    @Column(nullable = false)
    private Instant checkedAt = Instant.now();
}

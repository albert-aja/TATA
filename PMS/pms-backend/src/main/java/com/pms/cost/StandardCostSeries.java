package com.pms.cost;

import com.pms.platform.audit.BaseEntity;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Table;
import java.util.UUID;
import lombok.Getter;
import lombok.Setter;

@Entity
@Table(schema = "cost", name = "standard_cost_series")
@Getter
@Setter
class StandardCostSeries extends BaseEntity {
    @Column(nullable = false)
    private UUID itemId;

    @Column(nullable = false)
    private UUID factoryId;

    @Column(nullable = false)
    private UUID legalEntityId;

    @Column(nullable = false, length = 10)
    private String baseUom;

    @Column(nullable = false, columnDefinition = "char(3)", length = 3)
    private String currency = "IDR";
}

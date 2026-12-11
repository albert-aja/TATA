package com.pms.item;

import com.pms.platform.audit.BaseEntity;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Table;
import java.math.BigDecimal;
import java.util.UUID;
import lombok.Getter;
import lombok.Setter;

/** Activation of a global item in one factory. factoryId/defaultWarehouseId are plain ids validated through platform interfaces. */
@Entity
@Table(schema = "item", name = "item_factory")
@Getter
@Setter
class ItemFactory extends BaseEntity {
    @Column(nullable = false) private UUID itemId;
    @Column(nullable = false) private UUID factoryId;
    @Column(nullable = false) private boolean active = true;
    private UUID defaultWarehouseId;
    @Column(precision = 18, scale = 4) private BigDecimal reorderPoint;
    @Column(precision = 18, scale = 4) private BigDecimal safetyStock;
}

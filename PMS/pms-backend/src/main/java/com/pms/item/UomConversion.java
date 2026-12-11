package com.pms.item;

import com.pms.platform.audit.BaseEntity;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Table;
import java.math.BigDecimal;
import java.util.UUID;
import lombok.Getter;
import lombok.Setter;

@Entity
@Table(schema = "item", name = "uom_conversion")
@Getter
@Setter
class UomConversion extends BaseEntity {
    private UUID itemId;
    @Column(nullable = false, length = 10) private String fromUom;
    @Column(nullable = false, length = 10) private String toUom;
    @Column(nullable = false, precision = 18, scale = 6) private BigDecimal factor;
}

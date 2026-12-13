package com.pms.item;

import com.pms.platform.audit.BaseEntity;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Table;
import java.util.UUID;
import lombok.Getter;
import lombok.Setter;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

/** Global item master. Stock and activation live elsewhere and are factory-scoped. */
@Entity
@Table(schema = "item", name = "item")
@Getter
@Setter
class Item extends BaseEntity {
    @Column(nullable = false, length = 40) private String code;
    @Column(nullable = false, length = 200) private String name;
    @Enumerated(EnumType.STRING) @Column(nullable = false, length = 15) private ItemKind kind;
    private UUID categoryId;
    @Column(nullable = false, length = 10) private String baseUom;
    @Column(name = "is_lot_tracked", nullable = false) private boolean lotTracked;
    @Column(name = "is_serial_tracked", nullable = false) private boolean serialTracked;
    @JdbcTypeCode(SqlTypes.JSON) @Column(columnDefinition = "jsonb") private String lotPolicy;
    @JdbcTypeCode(SqlTypes.JSON) @Column(columnDefinition = "jsonb") private String serialPolicy;
    private Integer shelfLifeDays;
    @Column(length = 14) private String gtin;
    @Column(name = "is_purchased", nullable = false) private boolean purchased;
    @Column(name = "is_manufactured", nullable = false) private boolean manufactured;
    @Column(name = "is_sold_externally", nullable = false) private boolean soldExternally;
    @Enumerated(EnumType.STRING) @Column(name = "cost_granularity", nullable = false, length = 10) private CostGranularity costGranularity = CostGranularity.LOT;
    @Enumerated(EnumType.STRING) @Column(nullable = false, length = 10) private ItemStatus status = ItemStatus.ACTIVE;
    @JdbcTypeCode(SqlTypes.JSON) @Column(columnDefinition = "jsonb", nullable = false) private String attributes = "{}";
}

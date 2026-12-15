package com.pms.inventory;

import com.pms.platform.audit.BaseEntity;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Table;
import java.time.Instant;
import java.util.UUID;
import lombok.Getter;
import lombok.Setter;

/** Pallet header; contents live in inv.pallet_content and are read/written with SQL. */
@Entity
@Table(schema = "inv", name = "pallet")
@Getter
@Setter
class Pallet extends BaseEntity {
    @Column(nullable = false, length = 30) private String code;
    @Column(nullable = false) private UUID factoryId;
    @Column(nullable = false) private UUID warehouseId;
    private UUID binId;
    @Column(nullable = false, length = 15) private String status = "OPEN";
    private Instant labelPrintedAt;
    private UUID commandId;
}

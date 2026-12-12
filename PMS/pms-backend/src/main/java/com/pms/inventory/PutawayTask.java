package com.pms.inventory;

import com.pms.platform.audit.BaseEntity;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Table;
import java.time.Instant;
import java.util.UUID;
import lombok.Getter;
import lombok.Setter;

@Entity
@Table(schema = "inv", name = "putaway_task")
@Getter
@Setter
class PutawayTask extends BaseEntity {
    @Column(nullable = false, length = 60) private String no;
    @Column(nullable = false) private UUID factoryId;
    @Column(nullable = false) private UUID warehouseId;
    @Column(nullable = false) private UUID palletId;
    private UUID fromBinId;
    @Column(nullable = false) private UUID toBinId;
    @Column(nullable = false, length = 10) private String status = "OPEN";
    private UUID commandId;
    private UUID doneCommandId;
    private UUID doneBy;
    private Instant doneAt;
}

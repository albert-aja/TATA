package com.pms.org;

import com.pms.platform.audit.BaseEntity;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Table;
import java.util.UUID;
import lombok.Getter;
import lombok.Setter;

@Entity
@Table(schema = "org", name = "bin")
@Getter
@Setter
class Bin extends BaseEntity {
    @Column(nullable = false) private UUID warehouseId;
    @Column(nullable = false, length = 40) private String code;
    @Column(length = 20) private String zone;
    @Column(length = 20) private String aisle;
    @Column(length = 20) private String rack;
    @Column(length = 20) private String level;
    @Column(length = 20) private String position;
    @Column(length = 30) private String binType;
    @Column(length = 200) private String capacityNote;
    @Column(nullable = false) private boolean active = true;
}

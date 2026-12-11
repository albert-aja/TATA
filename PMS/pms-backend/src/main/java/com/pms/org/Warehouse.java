package com.pms.org;

import com.pms.platform.audit.BaseEntity;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Table;
import java.util.UUID;
import lombok.Getter;
import lombok.Setter;

@Entity
@Table(schema = "org", name = "warehouse")
@Getter
@Setter
class Warehouse extends BaseEntity {
    @Column(nullable = false) private UUID factoryId;
    @Column(nullable = false, length = 30) private String code;
    @Column(nullable = false, length = 150) private String name;
    @Column(nullable = false, length = 20) private String type = "MIXED";
    @Column(nullable = false) private boolean active = true;
}

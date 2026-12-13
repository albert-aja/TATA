package com.pms.cost;

import com.pms.platform.audit.BaseEntity;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Table;
import java.util.UUID;
import lombok.Getter;
import lombok.Setter;

@Entity
@Table(schema = "cost", name = "overhead_pool")
@Getter
@Setter
class OverheadPool extends BaseEntity {
    @Column(nullable = false)
    private UUID factoryId;

    @Column(nullable = false)
    private UUID legalEntityId;

    @Column(nullable = false, length = 40)
    private String code;

    @Column(nullable = false, length = 150)
    private String name;

    @Column(nullable = false)
    private boolean active = true;
}

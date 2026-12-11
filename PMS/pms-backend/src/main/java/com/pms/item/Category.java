package com.pms.item;

import com.pms.platform.audit.BaseEntity;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Table;
import java.util.UUID;
import lombok.Getter;
import lombok.Setter;

@Entity
@Table(schema = "item", name = "category")
@Getter
@Setter
class Category extends BaseEntity {
    @Column(nullable = false, length = 40) private String code;
    @Column(nullable = false, length = 150) private String name;
    private UUID parentId;
    @Column(nullable = false) private boolean active = true;
}

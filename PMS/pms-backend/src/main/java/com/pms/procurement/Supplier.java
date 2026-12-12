package com.pms.procurement;

import com.pms.platform.audit.BaseEntity;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Table;
import lombok.Getter;
import lombok.Setter;

@Entity
@Table(schema = "proc", name = "supplier")
@Getter
@Setter
class Supplier extends BaseEntity {
    @Column(nullable = false, length = 30) private String code;
    @Column(nullable = false, length = 150) private String name;
    @Column(length = 200) private String contact;
    @Column(length = 100) private String paymentTerms;
    @Column(nullable = false) private boolean active = true;
}

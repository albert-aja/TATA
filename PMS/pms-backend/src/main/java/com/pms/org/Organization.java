package com.pms.org;

import com.pms.platform.audit.BaseEntity;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Table;
import lombok.Getter;
import lombok.Setter;

@Entity
@Table(schema = "org", name = "organization")
@Getter
@Setter
class Organization extends BaseEntity {
    @Column(nullable = false, unique = true, length = 30) private String code;
    @Column(nullable = false, length = 150) private String name;
    @Column(nullable = false) private boolean active = true;
}

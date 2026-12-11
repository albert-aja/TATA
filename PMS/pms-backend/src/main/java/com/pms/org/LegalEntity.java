package com.pms.org;

import com.pms.platform.audit.BaseEntity;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Table;
import java.util.UUID;
import lombok.Getter;
import lombok.Setter;

@Entity
@Table(schema = "org", name = "legal_entity")
@Getter
@Setter
class LegalEntity extends BaseEntity {
    @Column(nullable = false) private UUID organizationId;
    @Column(nullable = false, unique = true, length = 30) private String code;
    @Column(nullable = false, length = 150) private String name;
    @Column(length = 60) private String registrationNo;
    @Column(nullable = false) private boolean active = true;
}

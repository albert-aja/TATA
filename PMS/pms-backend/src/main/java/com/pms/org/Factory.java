package com.pms.org;

import com.pms.platform.audit.BaseEntity;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Table;
import java.util.UUID;
import lombok.Getter;
import lombok.Setter;

@Entity
@Table(schema = "org", name = "factory")
@Getter
@Setter
class Factory extends BaseEntity {
    @Column(nullable = false) private UUID organizationId;
    @Column(nullable = false) private UUID legalEntityId;
    @Column(nullable = false, unique = true, length = 30) private String code;
    @Column(nullable = false, length = 150) private String name;
    @Column(length = 300) private String address;
    @Column(nullable = false, length = 60) private String timezone = "UTC";
    @Column(nullable = false) private boolean active = true;
}

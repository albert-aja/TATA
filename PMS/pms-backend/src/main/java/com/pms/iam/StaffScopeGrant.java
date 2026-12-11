package com.pms.iam;

import com.pms.platform.audit.BaseEntity;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Table;
import java.time.Instant;
import java.util.UUID;
import lombok.Getter;
import lombok.Setter;

@Entity
@Table(schema = "iam", name = "staff_scope_grant")
@Getter
@Setter
public class StaffScopeGrant extends BaseEntity {
    @Column(nullable = false) private UUID staffProfileId;
    @Column(nullable = false) private UUID roleId;
    @Column(nullable = false, length = 15) private String scopeType;
    private UUID scopeId;
    private Instant validFrom;
    private Instant validTo;
    private UUID grantedBy;
    @Column(length = 300) private String reason;
    private Instant revokedAt;
}

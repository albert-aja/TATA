package com.pms.iam;

import com.pms.platform.audit.BaseEntity;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Table;
import java.time.Instant;
import lombok.Getter;
import lombok.Setter;

/** Lean local staff profile; identity key is (issuer, subject) — ADR-012. */
@Entity
@Table(schema = "iam", name = "staff_profile")
@Getter
@Setter
public class StaffProfile extends BaseEntity {

    @Column(nullable = false, length = 300)
    private String identityIssuer;

    @Column(nullable = false, length = 200)
    private String authSubject;

    @Column(length = 40)
    private String employeeNo;

    @Column(nullable = false, length = 150)
    private String fullName;

    @Column(length = 200)
    private String email;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 10)
    private StaffStatus status = StaffStatus.ACTIVE;

    private Instant lastLoginAt;
}

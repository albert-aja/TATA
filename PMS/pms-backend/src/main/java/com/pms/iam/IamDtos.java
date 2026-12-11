package com.pms.iam;

import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import java.time.Instant;
import java.util.UUID;

record StaffRequest(@NotBlank @Size(max = 300) String issuer, @NotBlank @Size(max = 200) String subject,
                    @NotBlank @Size(max = 150) String fullName, @Email @Size(max = 200) String email,
                    @Size(max = 40) String employeeNo) { }

record StaffResponse(UUID id, String issuer, String subject, String fullName, String email, String status) {
    static StaffResponse of(StaffProfile p) {
        return new StaffResponse(p.getId(), p.getIdentityIssuer(), p.getAuthSubject(), p.getFullName(), p.getEmail(), p.getStatus().name());
    }
}

record GrantRequest(@NotBlank String roleCode, @NotBlank String scopeType, UUID scopeId,
                    Instant validFrom, Instant validTo, @Size(max = 300) String reason) { }

record GrantResponse(UUID id, UUID staffProfileId, String roleCode, String scopeType, UUID scopeId, String scopeName,
                     Instant validFrom, Instant validTo, Instant revokedAt) { }

record RoleResponse(UUID id, String code, String name, java.util.List<String> permissions) { }

record MeGrant(String roleCode, String scopeType, UUID scopeId, String scopeName) { }

record MeResponse(UUID staffProfileId, String fullName, String email, java.util.Set<String> permissions,
                  java.util.Set<String> orgWidePermissions, java.util.List<MeGrant> grants) { }

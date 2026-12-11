package com.pms.iam;

import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;

interface RoleRepository extends JpaRepository<Role, UUID> {
    Optional<Role> findByCode(String code);
}

interface StaffScopeGrantRepository extends JpaRepository<StaffScopeGrant, UUID> {
    java.util.List<StaffScopeGrant> findAllByStaffProfileIdOrderByCreatedAtDesc(UUID staffProfileId);
}

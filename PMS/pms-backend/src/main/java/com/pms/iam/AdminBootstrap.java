package com.pms.iam;

import com.pms.platform.audit.AuditService;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

/** Creates the first super admin once, when configured and no profile exists for that identity. */
@Component
public class AdminBootstrap implements ApplicationRunner {

    private final StaffProfileRepository profiles;
    private final RoleRepository roles;
    private final StaffScopeGrantRepository grants;
    private final AuditService audit;
    private final String issuer;
    private final String subject;

    AdminBootstrap(StaffProfileRepository profiles, RoleRepository roles, StaffScopeGrantRepository grants, AuditService audit,
                   @Value("${pms.bootstrap.admin-issuer:}") String issuer,
                   @Value("${pms.bootstrap.admin-subject:}") String subject) {
        this.profiles = profiles;
        this.roles = roles;
        this.grants = grants;
        this.audit = audit;
        this.issuer = issuer;
        this.subject = subject;
    }

    @Override
    @Transactional
    public void run(ApplicationArguments args) {
        if (issuer.isBlank() || subject.isBlank()
                || profiles.findByIdentityIssuerAndAuthSubject(issuer, subject).isPresent()) {
            return;
        }
        StaffProfile p = new StaffProfile();
        p.setIdentityIssuer(issuer);
        p.setAuthSubject(subject);
        p.setFullName("Bootstrap administrator");
        p = profiles.saveAndFlush(p);
        StaffScopeGrant g = new StaffScopeGrant();
        g.setStaffProfileId(p.getId());
        g.setRoleId(roles.findByCode("SUPER_ADMIN").orElseThrow().getId());
        g.setScopeType("ORG");
        g.setReason("bootstrap");
        grants.saveAndFlush(g);
        audit.record("BOOTSTRAP_ADMIN_CREATED", "staff_profile", p.getId(), null, null, null);
    }
}

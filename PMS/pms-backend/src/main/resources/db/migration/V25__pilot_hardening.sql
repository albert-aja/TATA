-- Phase 5d: Pilot hardening & operational visibility (docs/architecture/11-non-functional-and-security.md §5).

insert into iam.permission(code, description) values
    ('OPS_VIEW', 'View system operational health, outbox backlog, and scheduled job run status (org-wide)');

insert into iam.role_permission(role_id, permission_code)
    select r.id, 'OPS_VIEW'
      from iam.role r
     where r.code = 'SUPER_ADMIN';

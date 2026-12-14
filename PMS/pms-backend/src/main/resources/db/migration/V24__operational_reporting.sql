-- Phase 5c: Operational reporting, OEE-lite & CSV exports (docs/architecture/10-operational-capabilities.md §4.3).

insert into iam.permission(code, description) values
    ('REPORT_VIEW',   'View operational reports (additionally gated per domain permission and factory scope)'),
    ('REPORT_EXPORT', 'Export operational reports as CSV (additionally gated per domain permission and factory scope)');

insert into iam.role_permission(role_id, permission_code)
    select r.id, p.code
      from iam.role r
     cross join (values ('REPORT_VIEW'), ('REPORT_EXPORT')) as p(code)
     where r.code in ('SUPER_ADMIN', 'FACTORY_MANAGER');

insert into iam.role_permission(role_id, permission_code)
    select r.id, 'REPORT_VIEW'
      from iam.role r
     where r.code = 'VIEWER';

insert into iam.permission(code, description) values
    ('ORG_VIEW',     'View organization, legal entities, factories, warehouses'),
    ('ORG_MANAGE',   'Create and change legal entities, factories, warehouses'),
    ('STAFF_VIEW',   'View staff profiles and grants'),
    ('STAFF_MANAGE', 'Create and deactivate staff profiles'),
    ('SCOPE_GRANT',  'Grant and revoke role scopes'),
    ('AUDIT_VIEW',   'View the audit log');

insert into iam.role(id, code, name, system_role) values
    (gen_random_uuid(), 'SUPER_ADMIN',     'Super administrator', true),
    (gen_random_uuid(), 'FACTORY_MANAGER', 'Factory manager',     true),
    (gen_random_uuid(), 'VIEWER',          'Viewer',              true);

insert into iam.role_permission(role_id, permission_code)
    select r.id, p.code from iam.role r cross join iam.permission p where r.code = 'SUPER_ADMIN';
insert into iam.role_permission(role_id, permission_code)
    select r.id, 'ORG_VIEW' from iam.role r where r.code in ('FACTORY_MANAGER', 'VIEWER');

-- PMS foundation schema: org, iam, audit (docs/architecture/04-pms-database-design.md §3, §11)
-- Owned only by pms-backend; no reference to any other system's database.

create schema if not exists org;
create schema if not exists iam;
create schema if not exists audit;

-- ---------------------------------------------------------------- org
create table org.organization (
    id          uuid primary key default gen_random_uuid(),
    created_at  timestamptz not null default now(),
    updated_at  timestamptz not null default now(),
    created_by  uuid,
    updated_by  uuid,
    version     bigint not null default 0,
    code        varchar(30)  not null unique,
    name        varchar(150) not null,
    active      boolean not null default true
);

create table org.legal_entity (
    id              uuid primary key default gen_random_uuid(),
    created_at      timestamptz not null default now(),
    updated_at      timestamptz not null default now(),
    created_by      uuid,
    updated_by      uuid,
    version         bigint not null default 0,
    organization_id uuid not null references org.organization(id),
    code            varchar(30)  not null unique,
    name            varchar(150) not null,
    registration_no varchar(60),
    active          boolean not null default true
);

create table org.factory (
    id              uuid primary key default gen_random_uuid(),
    created_at      timestamptz not null default now(),
    updated_at      timestamptz not null default now(),
    created_by      uuid,
    updated_by      uuid,
    version         bigint not null default 0,
    organization_id uuid not null references org.organization(id),
    legal_entity_id uuid not null references org.legal_entity(id),
    code            varchar(30)  not null unique,
    name            varchar(150) not null,
    address         varchar(300),
    timezone        varchar(60) not null default 'UTC',
    active          boolean not null default true
);
create index ix_factory_legal_entity on org.factory(legal_entity_id);

create table org.warehouse (
    id          uuid primary key default gen_random_uuid(),
    created_at  timestamptz not null default now(),
    updated_at  timestamptz not null default now(),
    created_by  uuid,
    updated_by  uuid,
    version     bigint not null default 0,
    factory_id  uuid not null references org.factory(id),
    code        varchar(30)  not null,
    name        varchar(150) not null,
    type        varchar(20)  not null default 'MIXED'
                check (type in ('RAW','WIP','FG','QUARANTINE','SCRAP','PACKAGING','MIXED')),
    active      boolean not null default true,
    unique (factory_id, code)
);

create table org.bin (
    id            uuid primary key default gen_random_uuid(),
    created_at    timestamptz not null default now(),
    updated_at    timestamptz not null default now(),
    created_by    uuid,
    updated_by    uuid,
    version       bigint not null default 0,
    warehouse_id  uuid not null references org.warehouse(id),
    code          varchar(40) not null,
    zone          varchar(20),
    aisle         varchar(20),
    rack          varchar(20),
    level         varchar(20),
    position      varchar(20),
    bin_type      varchar(30),
    capacity_note varchar(200),
    active        boolean not null default true,
    unique (warehouse_id, code)
);

create table org.workstation (
    id                uuid primary key default gen_random_uuid(),
    created_at        timestamptz not null default now(),
    updated_at        timestamptz not null default now(),
    created_by        uuid,
    updated_by        uuid,
    version           bigint not null default 0,
    factory_id        uuid not null references org.factory(id),
    code              varchar(30)  not null,
    name              varchar(150) not null,
    type              varchar(40),
    capacity_per_hour numeric(18,4),
    active            boolean not null default true,
    unique (factory_id, code)
);

-- ---------------------------------------------------------------- iam
create table iam.permission (
    code        varchar(60) primary key,
    description varchar(200) not null
);

create table iam.role (
    id          uuid primary key default gen_random_uuid(),
    created_at  timestamptz not null default now(),
    updated_at  timestamptz not null default now(),
    created_by  uuid,
    updated_by  uuid,
    version     bigint not null default 0,
    code        varchar(40)  not null unique,
    name        varchar(100) not null,
    system_role boolean not null default false
);

create table iam.role_permission (
    role_id         uuid not null references iam.role(id),
    permission_code varchar(60) not null references iam.permission(code),
    primary key (role_id, permission_code)
);

create table iam.staff_profile (
    id              uuid primary key default gen_random_uuid(),
    created_at      timestamptz not null default now(),
    updated_at      timestamptz not null default now(),
    created_by      uuid,
    updated_by      uuid,
    version         bigint not null default 0,
    identity_issuer varchar(300) not null,
    auth_subject    varchar(200) not null,
    employee_no     varchar(40),
    full_name       varchar(150) not null,
    email           varchar(200),
    status          varchar(10) not null default 'ACTIVE' check (status in ('ACTIVE','INACTIVE')),
    last_login_at   timestamptz,
    unique (identity_issuer, auth_subject)
);

create table iam.staff_scope_grant (
    id               uuid primary key default gen_random_uuid(),
    created_at       timestamptz not null default now(),
    updated_at       timestamptz not null default now(),
    created_by       uuid,
    updated_by       uuid,
    version          bigint not null default 0,
    staff_profile_id uuid not null references iam.staff_profile(id),
    role_id          uuid not null references iam.role(id),
    scope_type       varchar(15) not null check (scope_type in ('ORG','LEGAL_ENTITY','FACTORY','WAREHOUSE')),
    scope_id         uuid,
    valid_from       timestamptz,
    valid_to         timestamptz,
    granted_by       uuid,
    reason           varchar(300),
    revoked_at       timestamptz,
    check ((scope_type = 'ORG') = (scope_id is null)),
    check (valid_to is null or valid_from is null or valid_to > valid_from)
);
create index ix_grant_staff on iam.staff_scope_grant(staff_profile_id);

-- ---------------------------------------------------------------- audit
create table audit.audit_log (
    id             uuid primary key default gen_random_uuid(),
    at             timestamptz not null default now(),
    actor_id       uuid,
    action         varchar(60)  not null,
    entity_type    varchar(60)  not null,
    entity_id      uuid,
    factory_id     uuid,
    before_state   jsonb,
    after_state    jsonb,
    correlation_id uuid
);
create index ix_audit_entity on audit.audit_log(entity_type, entity_id);

create function audit.forbid_mutation() returns trigger language plpgsql as $$
begin
    raise exception 'audit.audit_log is append-only';
end;
$$;

create trigger trg_audit_log_append_only
    before update or delete on audit.audit_log
    for each row execute function audit.forbid_mutation();

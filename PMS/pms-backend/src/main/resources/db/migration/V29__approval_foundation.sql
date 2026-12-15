-- Phase A4: Shared Approval Foundation (policy-driven multi-step approvals, append-only history).

create schema if not exists approval;

create table approval.policy (
    id                  uuid primary key default gen_random_uuid(),
    doc_type            varchar(40) not null,
    name                varchar(120) not null,
    version             int not null check (version >= 1),
    status              varchar(15) not null check (status in ('DRAFT', 'ACTIVE', 'RETIRED')),
    scope_type          varchar(15) not null default 'ORG' check (scope_type in ('ORG', 'LEGAL_ENTITY', 'FACTORY', 'WAREHOUSE')),
    scope_id            uuid,
    allow_same_approver boolean not null default false,
    valid_from          timestamptz,
    valid_to            timestamptz,
    created_at          timestamptz not null default now(),
    updated_at          timestamptz not null default now(),
    created_by          uuid,
    updated_by          uuid
);

create unique index ux_approval_policy_active
    on approval.policy (doc_type, scope_type, coalesce(scope_id, '00000000-0000-0000-0000-000000000000'::uuid))
    where status = 'ACTIVE';

create unique index ux_approval_policy_version
    on approval.policy (doc_type, scope_type, coalesce(scope_id, '00000000-0000-0000-0000-000000000000'::uuid), version);

create table approval.policy_step (
    id                  uuid primary key default gen_random_uuid(),
    policy_id           uuid not null references approval.policy(id) on delete cascade,
    step_no             int not null check (step_no >= 1),
    name                varchar(120) not null,
    mode                varchar(15) not null default 'SEQUENTIAL' check (mode in ('SEQUENTIAL', 'PARALLEL_ALL', 'PARALLEL_ANY')),
    approver_permission varchar(60),
    approver_scope_rule varchar(20) not null default 'DOCUMENT_LOCATION' check (approver_scope_rule in ('DOCUMENT_LOCATION', 'ORG', 'NAMED')),
    min_approvals       int not null default 1 check (min_approvals >= 1),
    condition           jsonb,
    unique (policy_id, step_no)
);

create table approval.policy_step_approver (
    id               uuid primary key default gen_random_uuid(),
    step_id          uuid not null references approval.policy_step(id) on delete cascade,
    staff_profile_id uuid,
    role_id          uuid,
    check (staff_profile_id is not null or role_id is not null)
);
create index ix_approval_policy_step_approver_step on approval.policy_step_approver(step_id);

create table approval.request (
    id              uuid primary key default gen_random_uuid(),
    policy_id       uuid not null references approval.policy(id),
    policy_version  int not null,
    doc_type        varchar(40) not null,
    doc_id          uuid not null,
    doc_no          varchar(80) not null,
    factory_id      uuid,
    warehouse_id    uuid,
    requested_by    uuid not null,
    requested_at    timestamptz not null default now(),
    status          varchar(15) not null default 'PENDING' check (status in ('PENDING', 'APPROVED', 'REJECTED', 'CANCELLED', 'SUPERSEDED')),
    current_step_no int not null default 1,
    metrics         jsonb not null default '{}'::jsonb,
    resolution_note varchar(500),
    resolved_at     timestamptz,
    command_id      uuid unique
);

create unique index ux_approval_request_pending on approval.request(doc_type, doc_id) where status = 'PENDING';
create index ix_approval_request_doc on approval.request(doc_type, doc_id, requested_at desc);
create index ix_approval_request_status on approval.request(status, factory_id, requested_at desc);

create table approval.request_step (
    id                  uuid primary key default gen_random_uuid(),
    request_id          uuid not null references approval.request(id) on delete cascade,
    policy_step_id      uuid references approval.policy_step(id),
    step_no             int not null check (step_no >= 1),
    name                varchar(120) not null,
    mode                varchar(15) not null,
    approver_permission varchar(60),
    approver_scope_rule varchar(20) not null,
    min_approvals       int not null default 1,
    status              varchar(15) not null check (status in ('WAITING', 'ACTIVE', 'APPROVED', 'REJECTED', 'SKIPPED')),
    activated_at        timestamptz,
    completed_at        timestamptz,
    unique (request_id, step_no)
);
create index ix_approval_request_step_req on approval.request_step(request_id, step_no);

create table approval.decision (
    id              uuid primary key default gen_random_uuid(),
    request_step_id uuid not null references approval.request_step(id) on delete cascade,
    decided_by      uuid not null,
    decision        varchar(15) not null check (decision in ('APPROVE', 'REJECT')),
    reason          varchar(500),
    decided_at      timestamptz not null default now(),
    via             varchar(10) not null default 'WEB' check (via in ('WEB', 'MOBILE')),
    command_id      uuid unique,
    unique (request_step_id, decided_by)
);

create table approval.history (
    id         uuid primary key default gen_random_uuid(),
    request_id uuid not null references approval.request(id) on delete cascade,
    at         timestamptz not null default now(),
    actor_id   uuid,
    event      varchar(25) not null check (event in ('SUBMITTED', 'STEP_ACTIVATED', 'APPROVED', 'REJECTED', 'CANCELLED', 'RESUBMITTED', 'SUPERSEDED', 'POLICY_CHANGED')),
    note       varchar(500),
    before     jsonb,
    after      jsonb
);
create index ix_approval_history_req on approval.history(request_id, at);

create or replace function approval.prevent_history_mutation() returns trigger as $$
begin
    raise exception 'approval.history is append-only';
end;
$$ language plpgsql;

create trigger trg_approval_history_immutable
    before update or delete on approval.history
    for each row execute function approval.prevent_history_mutation();

insert into iam.permission(code, description) values
    ('APPROVAL_VIEW',          'View approval inbox, approval requests, and approval policies'),
    ('APPROVAL_POLICY_MANAGE', 'Create, edit, activate, and retire approval policies');

insert into iam.role_permission(role_id, permission_code)
    select r.id, 'APPROVAL_VIEW'
      from iam.role r
     where r.code in ('SUPER_ADMIN', 'FACTORY_MANAGER', 'VIEWER');

insert into iam.role_permission(role_id, permission_code)
    select r.id, 'APPROVAL_POLICY_MANAGE'
      from iam.role r
     where r.code = 'SUPER_ADMIN';

-- Default single-step active policies matching existing module permissions so existing flows work with zero manual setup.
insert into approval.policy(id, doc_type, name, version, status, scope_type, scope_id, allow_same_approver) values
    ('a4000000-0000-0000-0000-000000000001', 'ADJUSTMENT',      'Default Stock Adjustment Approval',  1, 'ACTIVE', 'ORG', null, false),
    ('a4000000-0000-0000-0000-000000000002', 'PURCHASE_ORDER',  'Default Purchase Order Approval',    1, 'ACTIVE', 'ORG', null, false),
    ('a4000000-0000-0000-0000-000000000003', 'BOM_VERSION',     'Default BOM Version Approval',       1, 'ACTIVE', 'ORG', null, false),
    ('a4000000-0000-0000-0000-000000000004', 'ROUTING_VERSION', 'Default Routing Version Approval',   1, 'ACTIVE', 'ORG', null, false),
    ('a4000000-0000-0000-0000-000000000005', 'STOCK_COUNT',     'Default Stock Count Approval',       1, 'ACTIVE', 'ORG', null, false);

insert into approval.policy_step(id, policy_id, step_no, name, mode, approver_permission, approver_scope_rule, min_approvals, condition) values
    ('b4000000-0000-0000-0000-000000000001', 'a4000000-0000-0000-0000-000000000001', 1, 'Warehouse Adjustment Approval', 'SEQUENTIAL', 'INV_ADJUST_APPROVE', 'DOCUMENT_LOCATION', 1, null),
    ('b4000000-0000-0000-0000-000000000002', 'a4000000-0000-0000-0000-000000000002', 1, 'Procurement Approval',          'SEQUENTIAL', 'PROC_APPROVE',       'DOCUMENT_LOCATION', 1, null),
    ('b4000000-0000-0000-0000-000000000003', 'a4000000-0000-0000-0000-000000000003', 1, 'Engineering BOM Approval',      'SEQUENTIAL', 'BOM_APPROVE',        'ORG',               1, null),
    ('b4000000-0000-0000-0000-000000000004', 'a4000000-0000-0000-0000-000000000004', 1, 'Engineering Routing Approval',  'SEQUENTIAL', 'ROUTING_APPROVE',    'ORG',               1, null),
    ('b4000000-0000-0000-0000-000000000005', 'a4000000-0000-0000-0000-000000000005', 1, 'Stock Count Approval',          'SEQUENTIAL', 'INV_COUNT_APPROVE',  'DOCUMENT_LOCATION', 1, null);

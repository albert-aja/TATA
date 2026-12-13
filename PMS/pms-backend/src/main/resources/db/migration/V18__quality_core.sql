-- Phase 4a: Quality core (defect codes, inspection plans/checklists, inspections, results, defects, attachments, incoming QC hold).
create schema if not exists qc;

create table qc.defect_code (
    id               uuid primary key default gen_random_uuid(),
    created_at       timestamptz not null default now(),
    updated_at       timestamptz not null default now(),
    created_by       uuid,
    updated_by       uuid,
    version          bigint not null default 0,
    code             varchar(40)  not null,
    name             varchar(150) not null,
    category         varchar(40)  not null,
    default_severity varchar(12)  not null default 'MAJOR' check (default_severity in ('MINOR','MAJOR','CRITICAL')),
    active           boolean not null default true
);
create unique index ux_qc_defect_code on qc.defect_code (upper(code));

insert into qc.defect_code(code, name, category, default_severity) values
    ('DIM-OUT',     'Dimensional out of spec',         'DIMENSIONAL',   'MAJOR'),
    ('VIS-SCRATCH', 'Surface scratch/blemish',         'VISUAL',        'MINOR'),
    ('FUNC-FAIL',   'Functional failure',              'FUNCTIONAL',    'CRITICAL'),
    ('PKG-DMG',     'Packaging damage',                'PACKAGING',     'MINOR'),
    ('CONTAM',      'Contamination/foreign material',  'CONTAMINATION', 'CRITICAL');

create table qc.inspection_plan (
    id            uuid primary key default gen_random_uuid(),
    created_at    timestamptz not null default now(),
    updated_at    timestamptz not null default now(),
    created_by    uuid,
    updated_by    uuid,
    version       bigint not null default 0,
    code          varchar(40)  not null,
    name          varchar(180) not null,
    applies_to    varchar(15)  not null check (applies_to in ('INCOMING','IN_PROCESS','FINAL')),
    item_id       uuid references item.item(id),
    category_id   uuid references item.category(id),
    sampling_rule jsonb not null default '{}'::jsonb,
    plan_version  int not null default 1 check (plan_version > 0),
    status        varchar(12) not null default 'DRAFT' check (status in ('DRAFT','ACTIVE','ARCHIVED')),
    description   varchar(500),
    check (item_id is not null or category_id is not null),
    unique (code, plan_version)
);
create unique index ux_qc_active_plan_item on qc.inspection_plan (applies_to, item_id)
    where status = 'ACTIVE' and item_id is not null;
create unique index ux_qc_active_plan_cat on qc.inspection_plan (applies_to, category_id)
    where status = 'ACTIVE' and item_id is null and category_id is not null;

create table qc.checklist_item (
    id          uuid primary key default gen_random_uuid(),
    plan_id     uuid not null references qc.inspection_plan(id) on delete cascade,
    seq         int not null check (seq > 0),
    description varchar(300) not null,
    check_type  varchar(12)  not null check (check_type in ('PASS_FAIL','NUMERIC','TEXT','PHOTO')),
    spec_min    numeric(18,4),
    spec_max    numeric(18,4),
    uom         varchar(20),
    critical    boolean not null default false,
    required    boolean not null default true,
    unique (plan_id, seq),
    check (spec_min is null or spec_max is null or spec_min <= spec_max)
);

create table qc.inspection (
    id                  uuid primary key default gen_random_uuid(),
    created_at          timestamptz not null default now(),
    updated_at          timestamptz not null default now(),
    created_by          uuid,
    updated_by          uuid,
    version             bigint not null default 0,
    no                  varchar(60)  not null unique,
    plan_id             uuid not null references qc.inspection_plan(id),
    plan_code           varchar(40)  not null,
    plan_version        int not null,
    inspection_type     varchar(15)  not null check (inspection_type in ('INCOMING','IN_PROCESS','FINAL')),
    factory_id          uuid not null,
    subject_type        varchar(20)  not null check (subject_type in ('RECEIPT_LINE','WO_OPERATION','WO_OUTPUT','PALLET','LOT')),
    subject_id          uuid not null,
    item_id             uuid not null references item.item(id),
    lot_id              uuid,
    lot_no              varchar(60),
    sample_qty          numeric(18,4),
    uom                 varchar(10),
    status              varchar(15)  not null default 'OPEN' check (status in ('OPEN','PASSED','FAILED','CONDITIONAL')),
    inspector_id        uuid,
    started_at          timestamptz not null default now(),
    completed_at        timestamptz,
    decision_note       varchar(500),
    command_id          uuid unique,
    complete_command_id uuid unique
);
create index ix_qc_inspection_factory on qc.inspection (factory_id, status, created_at desc);
create index ix_qc_inspection_lot on qc.inspection (lot_id);
create index ix_qc_inspection_subject on qc.inspection (subject_type, subject_id);

create table qc.inspection_result (
    id                uuid primary key default gen_random_uuid(),
    inspection_id     uuid not null references qc.inspection(id) on delete cascade,
    checklist_item_id uuid not null references qc.checklist_item(id),
    value_text        varchar(500),
    value_numeric     numeric(18,4),
    result            varchar(10) not null check (result in ('PASS','FAIL','NA')),
    note              varchar(500),
    recorded_by       uuid,
    recorded_at       timestamptz not null default now(),
    unique (inspection_id, checklist_item_id)
);

create table qc.defect (
    id             uuid primary key default gen_random_uuid(),
    inspection_id  uuid not null references qc.inspection(id) on delete cascade,
    defect_code_id uuid not null references qc.defect_code(id),
    qty            numeric(18,4) not null check (qty > 0),
    severity       varchar(12) not null check (severity in ('MINOR','MAJOR','CRITICAL')),
    note           varchar(500),
    recorded_by    uuid,
    recorded_at    timestamptz not null default now(),
    command_id     uuid unique
);

create table qc.attachment (
    id           uuid primary key default gen_random_uuid(),
    factory_id   uuid not null,
    owner_type   varchar(20)  not null check (owner_type in ('INSPECTION','INSPECTION_RESULT','DEFECT','NCR')),
    owner_id     uuid not null,
    storage_key  varchar(300) not null unique,
    file_name    varchar(200) not null,
    content_type varchar(100) not null,
    size_bytes   bigint not null check (size_bytes > 0),
    sha256       varchar(64)  not null,
    captured_at  timestamptz not null default now(),
    captured_by  uuid
);
create index ix_qc_attachment_owner on qc.attachment (owner_type, owner_id);

alter table proc.goods_receipt_line add column if not exists lot_id uuid;
alter table proc.goods_receipt_line add column if not exists qc_status varchar(15) not null default 'NOT_REQUIRED'
    check (qc_status in ('NOT_REQUIRED','PENDING','PASSED','FAILED','CONDITIONAL'));

insert into iam.permission(code, description) values
    ('QC_VIEW',        'View QC plans, defect codes, inspections and attachments (per scope)'),
    ('QC_PLAN_MANAGE', 'Create, edit, activate and archive global QC inspection plans and defect codes (organization-wide)'),
    ('QC_INSPECT',     'Create inspections, record results, defects and attachments, and complete inspections (per factory scope)'),
    ('QC_OVERRIDE',    'Approve conditional QC release, critical-failure conditional release, or lot expiry extension (per factory scope)');

insert into iam.role_permission(role_id, permission_code)
    select r.id, p.code from iam.role r cross join (values ('QC_VIEW'), ('QC_PLAN_MANAGE'), ('QC_INSPECT'), ('QC_OVERRIDE')) as p(code)
     where r.code = 'SUPER_ADMIN';
insert into iam.role_permission(role_id, permission_code)
    select r.id, p.code from iam.role r cross join (values ('QC_VIEW'), ('QC_INSPECT'), ('QC_OVERRIDE')) as p(code)
     where r.code = 'FACTORY_MANAGER';
insert into iam.role_permission(role_id, permission_code)
    select r.id, 'QC_VIEW' from iam.role r where r.code = 'VIEWER';

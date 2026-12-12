-- Work orders core (docs/architecture/04-pms-database-design.md §8, Phase 3c-1). Ids of other modules are plain ids, validated through public APIs.
create schema if not exists wo;

create table wo.work_order (
    id                 uuid primary key default gen_random_uuid(),
    created_at         timestamptz not null default now(),
    updated_at         timestamptz not null default now(),
    created_by         uuid,
    updated_by         uuid,
    version            bigint not null default 0,
    no                 varchar(40) not null unique,
    factory_id         uuid not null,
    item_id            uuid not null,
    item_code          varchar(40) not null,
    item_name          varchar(200) not null,
    planned_qty        numeric(18,4) not null check (planned_qty > 0),
    uom                varchar(10) not null,
    planned_base_qty   numeric(18,4) not null check (planned_base_qty > 0),
    status             varchar(12) not null default 'DRAFT'
                       check (status in ('DRAFT','PLANNED','RELEASED','IN_PROGRESS','ON_HOLD','COMPLETED','CLOSED','CANCELLED')),
    planned_start      date,
    planned_end        date,
    priority           int not null default 5 check (priority between 1 and 9),
    output_warehouse_id uuid,
    bom_version_id     uuid,
    routing_version_id uuid,
    released_by        uuid,
    released_at        timestamptz,
    status_reason      varchar(300),
    check (planned_end is null or planned_start is null or planned_end >= planned_start)
);
create index ix_work_order_factory_status on wo.work_order (factory_id, status);

create table wo.wo_operation (
    id                   uuid primary key default gen_random_uuid(),
    wo_id                uuid not null references wo.work_order(id),
    seq                  int not null,
    routing_operation_id uuid,
    name                 varchar(150) not null,
    workstation_type     varchar(40) not null,
    workstation_id       uuid,
    workstation_code     varchar(30),
    status               varchar(12) not null default 'PENDING' check (status in ('PENDING','IN_PROGRESS','DONE','SKIPPED')),
    qc_required          boolean not null default false,
    planned_minutes      numeric(12,2) not null check (planned_minutes >= 0),
    actual_minutes       numeric(12,2),
    started_at           timestamptz,
    completed_at         timestamptz,
    unique (wo_id, seq)
);

create table wo.wo_material_requirement (
    id                uuid primary key default gen_random_uuid(),
    wo_id             uuid not null references wo.work_order(id),
    line_no           int not null,
    component_item_id uuid not null,
    component_code    varchar(40) not null,
    component_name    varchar(200) not null,
    required_qty      numeric(18,4) not null check (required_qty > 0),
    uom               varchar(10) not null,
    issue_method      varchar(10) not null check (issue_method in ('MANUAL','BACKFLUSH')),
    is_optional       boolean not null default false,
    issued_qty        numeric(18,4) not null default 0 check (issued_qty >= 0),
    consumed_qty      numeric(18,4) not null default 0 check (consumed_qty >= 0),
    returned_qty      numeric(18,4) not null default 0 check (returned_qty >= 0),
    unique (wo_id, line_no)
);

create table wo.wo_status_history (
    id         uuid primary key default gen_random_uuid(),
    wo_id      uuid not null references wo.work_order(id),
    from_status varchar(12),
    to_status  varchar(12) not null,
    reason     varchar(300),
    changed_by uuid,
    changed_at timestamptz not null default now()
);
create index ix_wo_status_history_wo on wo.wo_status_history (wo_id, changed_at);

insert into iam.permission(code, description) values
    ('WO_VIEW',    'View work orders (per factory scope)'),
    ('WO_MANAGE',  'Create and edit draft work orders, hold, resume and cancel them (per factory scope)'),
    ('WO_RELEASE', 'Release work orders, freezing the BOM and routing snapshot (per factory scope)');

insert into iam.role_permission(role_id, permission_code)
    select r.id, p.code from iam.role r cross join (values ('WO_VIEW'), ('WO_MANAGE'), ('WO_RELEASE')) as p(code)
     where r.code in ('SUPER_ADMIN', 'FACTORY_MANAGER');
insert into iam.role_permission(role_id, permission_code)
    select r.id, 'WO_VIEW' from iam.role r where r.code = 'VIEWER';

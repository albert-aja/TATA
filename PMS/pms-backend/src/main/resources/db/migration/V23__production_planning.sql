-- Phase 5b: Production planning and basic scheduling (docs/architecture/04-pms-database-design.md §8).
-- Standalone manufacturing operational planning: zero pricing, valuation, settlement, or tax columns (A5).

create table wo.production_plan (
    id            uuid primary key default gen_random_uuid(),
    created_at    timestamptz not null default now(),
    updated_at    timestamptz not null default now(),
    created_by    uuid,
    updated_by    uuid,
    version       bigint not null default 0,
    no            varchar(40) not null unique,
    factory_id    uuid not null,
    name          varchar(150) not null,
    period_from   date not null,
    period_to     date not null,
    status        varchar(12) not null default 'DRAFT'
                  check (status in ('DRAFT','CONFIRMED','CLOSED','CANCELLED')),
    notes         varchar(500),
    confirmed_by  uuid,
    confirmed_at  timestamptz,
    closed_by     uuid,
    closed_at     timestamptz,
    status_reason varchar(300),
    check (period_to >= period_from)
);
create index ix_production_plan_factory_period on wo.production_plan (factory_id, period_from, period_to);
create index ix_production_plan_factory_status on wo.production_plan (factory_id, status);

create table wo.plan_line (
    id                  uuid primary key default gen_random_uuid(),
    plan_id             uuid not null references wo.production_plan(id) on delete cascade,
    line_no             int not null,
    item_id             uuid not null,
    item_code           varchar(40) not null,
    item_name           varchar(200) not null,
    base_uom            varchar(10) not null,
    planned_qty         numeric(18,4) not null check (planned_qty > 0),
    uom                 varchar(10) not null,
    planned_base_qty    numeric(18,4) not null check (planned_base_qty > 0),
    due_date            date not null,
    priority            int not null default 5 check (priority between 1 and 9),
    source              varchar(12) not null default 'MANUAL' check (source in ('MANUAL','DEMAND')),
    source_ref          varchar(100),
    output_warehouse_id uuid,
    notes               varchar(300),
    unique (plan_id, line_no)
);
create index ix_plan_line_plan on wo.plan_line (plan_id);
create index ix_plan_line_item on wo.plan_line (item_id);

alter table wo.work_order
    add column plan_line_id uuid references wo.plan_line(id);
create index ix_work_order_plan_line on wo.work_order (plan_line_id) where plan_line_id is not null;

insert into iam.permission(code, description) values
    ('PLAN_VIEW',   'View production plans, material readiness, and workstation schedules (per factory scope)'),
    ('PLAN_MANAGE', 'Create, edit, confirm, close, and cancel production plans and adjust work order schedules (per factory scope)');

insert into iam.role_permission(role_id, permission_code)
    select r.id, p.code
      from iam.role r
     cross join (values ('PLAN_VIEW'), ('PLAN_MANAGE')) as p(code)
     where r.code in ('SUPER_ADMIN', 'FACTORY_MANAGER');

insert into iam.role_permission(role_id, permission_code)
    select r.id, 'PLAN_VIEW'
      from iam.role r
     where r.code = 'VIEWER';

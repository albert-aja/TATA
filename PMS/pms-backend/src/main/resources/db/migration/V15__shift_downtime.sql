-- Phase 3e-1: per-factory shifts, shift calendar, workstation shifts, ideal cycle seconds, and workstation downtime events.

create table org.shift (
    id               uuid primary key default gen_random_uuid(),
    created_at       timestamptz not null default now(),
    updated_at       timestamptz not null default now(),
    created_by       uuid,
    updated_by       uuid,
    version          bigint not null default 0,
    factory_id       uuid not null references org.factory(id),
    code             varchar(30) not null,
    name             varchar(120) not null,
    start_time       time not null,
    end_time         time not null,
    break_minutes    int not null default 0 check (break_minutes >= 0 and break_minutes < 1440),
    crosses_midnight boolean not null default false,
    active           boolean not null default true,
    unique (factory_id, code)
);
create index ix_shift_factory on org.shift(factory_id, active);

create table org.shift_calendar (
    id         uuid primary key default gen_random_uuid(),
    created_at timestamptz not null default now(),
    updated_at timestamptz not null default now(),
    created_by uuid,
    updated_by uuid,
    factory_id uuid not null references org.factory(id),
    shift_date date not null,
    shift_id   uuid not null references org.shift(id),
    is_working boolean not null default true,
    note       varchar(300),
    unique (factory_id, shift_date, shift_id)
);
create index ix_shift_calendar_lookup on org.shift_calendar(factory_id, shift_date);

create table org.workstation_shift (
    id             uuid primary key default gen_random_uuid(),
    created_at     timestamptz not null default now(),
    updated_at     timestamptz not null default now(),
    created_by     uuid,
    updated_by     uuid,
    workstation_id uuid not null references org.workstation(id),
    shift_id       uuid not null references org.shift(id),
    effective_from date not null,
    effective_to   date,
    active         boolean not null default true,
    check (effective_to is null or effective_to >= effective_from),
    unique (workstation_id, shift_id, effective_from)
);
create index ix_workstation_shift_ws on org.workstation_shift(workstation_id, active, effective_from, effective_to);

alter table rtg.routing_operation
    add column ideal_cycle_seconds numeric(12,3) check (ideal_cycle_seconds is null or ideal_cycle_seconds > 0);

create table wo.downtime_category (
    id         uuid primary key default gen_random_uuid(),
    created_at timestamptz not null default now(),
    updated_at timestamptz not null default now(),
    created_by uuid,
    updated_by uuid,
    code       varchar(30) not null unique,
    name       varchar(120) not null,
    planned    boolean not null default false,
    active     boolean not null default true
);

insert into wo.downtime_category(code, name, planned) values
    ('MECH',  'Mechanical failure',     false),
    ('ELEC',  'Electrical failure',     false),
    ('MATL',  'Material shortage',      false),
    ('CHGO',  'Changeover / setup',     true),
    ('QUAL',  'Quality hold',           false),
    ('MAINT', 'Planned maintenance',    true),
    ('OPR',   'Operator break / wait',  true),
    ('OTHER', 'Other downtime',         false);

create table wo.downtime_event (
    id               uuid primary key default gen_random_uuid(),
    created_at       timestamptz not null default now(),
    updated_at       timestamptz not null default now(),
    factory_id       uuid not null,
    workstation_id   uuid not null,
    workstation_code varchar(30) not null,
    wo_id            uuid references wo.work_order(id),
    wo_no            varchar(60),
    shift_id         uuid,
    category_id      uuid not null references wo.downtime_category(id),
    category_code    varchar(30) not null,
    planned          boolean not null default false,
    reason           varchar(300),
    started_at       timestamptz not null,
    ended_at         timestamptz,
    duration_seconds bigint,
    recorded_by      uuid not null,
    stopped_by       uuid,
    start_command_id uuid unique,
    stop_command_id  uuid unique,
    check (ended_at is null or ended_at >= started_at),
    check (duration_seconds is null or duration_seconds >= 0)
);
create index ix_downtime_event_factory on wo.downtime_event(factory_id, started_at desc);
create index ix_downtime_event_wo on wo.downtime_event(wo_id, started_at desc);
create unique index uq_wo_downtime_open_workstation on wo.downtime_event(workstation_id) where ended_at is null;

insert into iam.permission(code, description) values
    ('SHIFT_VIEW',      'View factory shifts, shift calendars, and workstation shift schedules'),
    ('SHIFT_MANAGE',    'Create and update factory shifts, calendars, and workstation assignments'),
    ('DOWNTIME_VIEW',   'View workstation downtime events and reason categories'),
    ('DOWNTIME_RECORD', 'Start and stop workstation downtime events'),
    ('DOWNTIME_MANAGE', 'Manage downtime reason categories');

insert into iam.role_permission(role_id, permission_code)
    select r.id, p.code
      from iam.role r
     cross join (values ('SHIFT_VIEW'), ('SHIFT_MANAGE'), ('DOWNTIME_VIEW'), ('DOWNTIME_RECORD'), ('DOWNTIME_MANAGE')) as p(code)
     where r.code in ('SUPER_ADMIN', 'FACTORY_MANAGER');

insert into iam.role_permission(role_id, permission_code)
    select r.id, p.code
      from iam.role r
     cross join (values ('SHIFT_VIEW'), ('DOWNTIME_VIEW')) as p(code)
     where r.code = 'VIEWER';

-- Phase 3e-3: replenishment signals and scheduled job run logs (postgres advisory locks).

create schema if not exists platform;

create table platform.job_run_log (
    id              uuid primary key default gen_random_uuid(),
    job_name        varchar(60) not null,
    instance_id     varchar(120) not null,
    started_at      timestamptz not null default now(),
    finished_at     timestamptz,
    status          varchar(20) not null check (status in ('RUNNING','SUCCEEDED','SKIPPED','FAILED')),
    items_processed int not null default 0 check (items_processed >= 0),
    error_message   varchar(500)
);
create index ix_job_run_log_lookup on platform.job_run_log(job_name, started_at desc);

create table inv.replenishment_signal (
    id              uuid primary key default gen_random_uuid(),
    created_at      timestamptz not null default now(),
    updated_at      timestamptz not null default now(),
    factory_id      uuid not null,
    item_id         uuid not null references item.item(id),
    item_code       varchar(40) not null,
    item_name       varchar(200) not null,
    base_uom        varchar(10) not null,
    on_hand_qty     numeric(18,4) not null,
    reserved_qty    numeric(18,4) not null,
    available_qty   numeric(18,4) not null,
    reorder_point   numeric(18,4) not null,
    safety_stock    numeric(18,4),
    suggested_qty   numeric(18,4) not null check (suggested_qty > 0),
    status          varchar(15) not null default 'OPEN' check (status in ('OPEN','ACKNOWLEDGED','RESOLVED')),
    acknowledged_by uuid,
    acknowledged_at timestamptz,
    resolved_at     timestamptz
);
create unique index uq_replenishment_signal_open on inv.replenishment_signal(factory_id, item_id)
    where status in ('OPEN', 'ACKNOWLEDGED');
create index ix_replenishment_signal_factory on inv.replenishment_signal(factory_id, status, updated_at desc);

-- Work order execution (docs/architecture/04-pms-database-design.md §8, Phase 3c-2). WIP is virtual: derived from wo_movement.
alter table wo.work_order add column completed_base_qty numeric(18,4) not null default 0 check (completed_base_qty >= 0);
alter table wo.work_order add column actual_start timestamptz;
alter table wo.work_order add column actual_end timestamptz;
alter table wo.wo_material_requirement add column scrapped_qty numeric(18,4) not null default 0 check (scrapped_qty >= 0);
alter table wo.wo_material_requirement add constraint ck_wo_requirement_wip
    check (consumed_qty + returned_qty + scrapped_qty <= issued_qty);

create table wo.wo_command (
    command_id   uuid primary key,
    wo_id        uuid not null references wo.work_order(id),
    kind         varchar(10) not null,
    request_hash varchar(64) not null,
    user_id      uuid,
    created_at   timestamptz not null default now()
);

create table wo.wo_movement (
    id             uuid primary key default gen_random_uuid(),
    wo_id          uuid not null references wo.work_order(id),
    kind           varchar(10) not null check (kind in ('ISSUE','RETURN','CONSUME','SCRAP','OUTPUT')),
    batch_id       uuid not null,
    line_idx       int not null,
    doc_no         varchar(60) not null,
    requirement_id uuid references wo.wo_material_requirement(id),
    item_id        uuid not null,
    item_code      varchar(40) not null,
    lot_id         uuid,
    lot_no         varchar(60),
    qty            numeric(18,4) not null check (qty > 0),
    uom            varchar(10) not null,
    qty_base       numeric(18,4) not null check (qty_base > 0),
    warehouse_id   uuid,
    bin_id         uuid,
    ledger_id      uuid,
    reason_code    varchar(40),
    serials        text[],
    recorded_by    uuid,
    recorded_at    timestamptz not null default now(),
    unique (batch_id, line_idx),
    check ((kind = 'OUTPUT' and requirement_id is null) or (kind <> 'OUTPUT' and requirement_id is not null)),
    check (kind <> 'SCRAP' or reason_code is not null)
);
create index ix_wo_movement_wo on wo.wo_movement (wo_id, recorded_at);
create index ix_wo_movement_lot on wo.wo_movement (lot_id) where lot_id is not null;

create function wo.forbid_movement_mutation() returns trigger language plpgsql as $$
begin
    raise exception 'wo_movement is append-only' using errcode = 'P0001';
end $$;
create trigger trg_wo_movement_append_only before update or delete on wo.wo_movement
    for each row execute function wo.forbid_movement_mutation();

insert into iam.permission(code, description) values
    ('WO_EXECUTE', 'Issue, return, consume, scrap, produce and complete on work orders (per factory scope)');
insert into iam.role_permission(role_id, permission_code)
    select r.id, 'WO_EXECUTE' from iam.role r where r.code in ('SUPER_ADMIN', 'FACTORY_MANAGER');

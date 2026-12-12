-- Phase 3c-3: material reservations, stock balance reserve invariant, expiry override permission, serial counter, and WO defects.
alter table inv.stock_balance
    add constraint ck_stock_balance_reserved_le_on_hand check (qty_reserved <= qty_on_hand);

create table inv.reservation (
    id              uuid primary key default gen_random_uuid(),
    created_at      timestamptz not null default now(),
    updated_at      timestamptz not null default now(),
    created_by      uuid,
    updated_by      uuid,
    factory_id      uuid not null,
    warehouse_id    uuid not null,
    bin_id          uuid,
    bin_key         uuid not null default '00000000-0000-0000-0000-000000000000',
    item_id         uuid not null references item.item(id),
    lot_id          uuid references inv.lot(id),
    lot_key         uuid not null default '00000000-0000-0000-0000-000000000000',
    inventory_class varchar(15) not null default 'RAW'
                    check (inventory_class in ('RAW','WIP','FG','REJECTED','SCRAP','PACKAGING','IN_TRANSIT_OUT')),
    qty_reserved    numeric(18,4) not null check (qty_reserved > 0),
    qty_fulfilled   numeric(18,4) not null default 0 check (qty_fulfilled >= 0 and qty_fulfilled <= qty_reserved),
    status          varchar(10) not null default 'ACTIVE'
                    check (status in ('ACTIVE','PARTIAL','CONSUMED','RELEASED')),
    source_doc_type varchar(30) not null,
    source_doc_id   uuid not null,
    source_line_id  uuid,
    expires_at      timestamptz,
    released_at     timestamptz,
    release_reason  varchar(200)
);
create index ix_reservation_source on inv.reservation(source_doc_type, source_doc_id, status);
create index ix_reservation_balance on inv.reservation(warehouse_id, bin_key, item_id, lot_key, inventory_class)
    where status in ('ACTIVE','PARTIAL');
create index ix_reservation_factory_item on inv.reservation(factory_id, item_id, status);

alter table wo.wo_material_requirement
    add column reserved_qty numeric(18,4) not null default 0 check (reserved_qty >= 0);

create table wo.serial_counter (
    item_id  uuid primary key,
    last_val bigint not null default 0 check (last_val >= 0)
);

create table wo.wo_defect (
    id            uuid primary key default gen_random_uuid(),
    wo_id         uuid not null references wo.work_order(id),
    batch_id      uuid not null unique,
    doc_no        varchar(60) not null,
    operation_seq int,
    item_id       uuid not null,
    item_code     varchar(40) not null,
    lot_id        uuid,
    lot_no        varchar(60),
    qty           numeric(18,4) not null check (qty > 0),
    uom           varchar(10) not null,
    defect_code   varchar(40) not null,
    severity      varchar(10) not null default 'MINOR' check (severity in ('MINOR','MAJOR','CRITICAL')),
    note          varchar(300),
    serials       text[],
    recorded_by   uuid,
    recorded_at   timestamptz not null default now()
);
create index ix_wo_defect_wo on wo.wo_defect(wo_id, recorded_at);

create function wo.forbid_defect_mutation() returns trigger language plpgsql as $$
begin
    raise exception 'wo_defect is append-only' using errcode = 'P0001';
end $$;
create trigger trg_wo_defect_append_only before update or delete on wo.wo_defect
    for each row execute function wo.forbid_defect_mutation();

insert into iam.permission(code, description) values
    ('WO_RESERVE',           'Reserve and release raw material stock for work orders (per factory scope)'),
    ('INV_EXPIRED_OVERRIDE', 'Override expiry block on operational stock issues with a mandatory reason');

insert into iam.role_permission(role_id, permission_code)
    select r.id, 'WO_RESERVE' from iam.role r where r.code in ('SUPER_ADMIN', 'FACTORY_MANAGER');

insert into iam.role_permission(role_id, permission_code)
    select r.id, 'INV_EXPIRED_OVERRIDE' from iam.role r where r.code = 'SUPER_ADMIN';

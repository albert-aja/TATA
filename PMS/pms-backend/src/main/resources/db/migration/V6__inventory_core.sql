-- Inventory core (docs/architecture/04-pms-database-design.md §6). Only the inventory module writes inv.*.
-- FKs only to item.* reference data; org ids (factory, warehouse, bin) are plain uuids validated through platform interfaces.
create schema if not exists inv;

create table inv.lot (
    id              uuid primary key default gen_random_uuid(),
    created_at      timestamptz not null default now(),
    updated_at      timestamptz not null default now(),
    created_by      uuid,
    updated_by      uuid,
    version         bigint not null default 0,
    item_id         uuid not null references item.item(id),
    lot_no          varchar(60) not null,
    supplier_lot_no varchar(60),
    manufactured_at timestamptz,
    expires_at      timestamptz,
    origin          varchar(12) not null default 'RECEIPT' check (origin in ('RECEIPT','PRODUCTION')),
    status          varchar(12) not null default 'AVAILABLE' check (status in ('AVAILABLE','QUARANTINE','REJECTED','EXPIRED')),
    source_doc_type varchar(30),
    source_doc_id   uuid,
    unique (item_id, lot_no)
);

create table inv.serial_unit (
    id              uuid primary key default gen_random_uuid(),
    created_at      timestamptz not null default now(),
    updated_at      timestamptz not null default now(),
    created_by      uuid,
    updated_by      uuid,
    version         bigint not null default 0,
    item_id         uuid not null references item.item(id),
    serial_no       varchar(100) not null,
    lot_id          uuid references inv.lot(id),
    status          varchar(15) not null check (status in ('IN_STOCK','RESERVED','ISSUED','CONSUMED','IN_TRANSIT_OUT','DISPATCHED','SCRAPPED','REJECTED','ADJUSTED_OUT')),
    factory_id      uuid not null,
    warehouse_id    uuid,
    bin_id          uuid,
    source_doc_type varchar(30),
    source_doc_id   uuid,
    unique (item_id, serial_no)
);
create index ix_serial_location on inv.serial_unit(warehouse_id, status);

create table inv.stock_ledger (
    id                 uuid primary key default gen_random_uuid(),
    occurred_at        timestamptz not null default now(),
    factory_id         uuid not null,
    warehouse_id       uuid not null,
    bin_id             uuid,
    item_id            uuid not null references item.item(id),
    lot_id             uuid references inv.lot(id),
    inventory_class    varchar(15) not null check (inventory_class in ('RAW','WIP','FG','REJECTED','SCRAP','PACKAGING','IN_TRANSIT_OUT')),
    movement_kind      varchar(20) not null check (movement_kind in ('ADJUST_IN','ADJUST_OUT','RECEIPT','PUTAWAY','TRANSFER_OUT','TRANSFER_IN',
                         'ISSUE_TO_WO','RETURN_FROM_WO','CONSUME','OUTPUT','SCRAP','REJECT','COUNT_ADJUST','DISPATCH_OUT','DISPATCH_CONFIRM')),
    qty_delta          numeric(18,4) not null check (qty_delta <> 0),
    uom                varchar(10) not null,
    qty_delta_base     numeric(18,4) not null check (qty_delta_base <> 0),
    source_doc_type    varchar(30) not null,
    source_doc_id      uuid not null,
    source_line_id     varchar(40) not null,
    reverses_ledger_id uuid references inv.stock_ledger(id),
    command_id         uuid unique,
    correlation_id     uuid,
    user_id            uuid,
    unique (source_doc_type, source_doc_id, source_line_id, movement_kind)
);
create index ix_ledger_item on inv.stock_ledger(item_id, occurred_at desc);
create index ix_ledger_warehouse on inv.stock_ledger(warehouse_id, occurred_at desc);

create function inv.forbid_ledger_mutation() returns trigger language plpgsql as $$
begin
    raise exception 'inv.stock_ledger is append-only; post a reversing entry instead';
end;
$$;

create trigger trg_stock_ledger_append_only
    before update or delete on inv.stock_ledger
    for each row execute function inv.forbid_ledger_mutation();

create table inv.stock_ledger_serial (
    ledger_id      uuid not null references inv.stock_ledger(id),
    serial_unit_id uuid not null references inv.serial_unit(id),
    primary key (ledger_id, serial_unit_id)
);

-- bin_key / lot_key hold the nil uuid for "no bin" / "no lot" so a single primary key works; bin_id / lot_id stay nullable.
create table inv.stock_balance (
    factory_id      uuid not null,
    warehouse_id    uuid not null,
    bin_key         uuid not null,
    item_id         uuid not null references item.item(id),
    lot_key         uuid not null,
    inventory_class varchar(15) not null check (inventory_class in ('RAW','WIP','FG','REJECTED','SCRAP','PACKAGING','IN_TRANSIT_OUT')),
    bin_id          uuid,
    lot_id          uuid references inv.lot(id),
    qty_on_hand     numeric(18,4) not null check (qty_on_hand >= 0),
    qty_reserved    numeric(18,4) not null default 0 check (qty_reserved >= 0),
    updated_at      timestamptz not null default now(),
    primary key (warehouse_id, bin_key, item_id, lot_key, inventory_class)
);
create index ix_balance_factory_item on inv.stock_balance(factory_id, item_id);

create table inv.adjustment (
    id            uuid primary key default gen_random_uuid(),
    created_at    timestamptz not null default now(),
    updated_at    timestamptz not null default now(),
    created_by    uuid,
    updated_by    uuid,
    version       bigint not null default 0,
    no            varchar(60) not null unique,
    factory_id    uuid not null,
    warehouse_id  uuid not null,
    reason        varchar(300) not null,
    status        varchar(12) not null default 'DRAFT' check (status in ('DRAFT','SUBMITTED','APPROVED','POSTED','REJECTED','CANCELLED')),
    submitted_by  uuid,
    approved_by   uuid,
    decided_at    timestamptz,
    decision_note varchar(300)
);
create index ix_adjustment_warehouse on inv.adjustment(warehouse_id, status);

create table inv.adjustment_line (
    id              uuid primary key default gen_random_uuid(),
    adjustment_id   uuid not null references inv.adjustment(id),
    line_no         int  not null,
    item_id         uuid not null references item.item(id),
    bin_id          uuid,
    lot_no          varchar(60),
    lot_id          uuid references inv.lot(id),
    manufactured_at timestamptz,
    expires_at      timestamptz,
    qty_delta       numeric(18,4) not null check (qty_delta <> 0),
    uom             varchar(10) not null,
    inventory_class varchar(15) not null default 'RAW' check (inventory_class in ('RAW','WIP','FG','REJECTED','SCRAP','PACKAGING','IN_TRANSIT_OUT')),
    serials         text[],
    unique (adjustment_id, line_no)
);

insert into iam.permission(code, description) values
    ('INV_VIEW',           'View stock, ledger, lots, serials and adjustments (per warehouse scope)'),
    ('INV_ADJUST',         'Create and submit stock adjustments (per warehouse scope)'),
    ('INV_ADJUST_APPROVE', 'Approve or reject stock adjustments (per warehouse scope; never your own)');

insert into iam.role_permission(role_id, permission_code)
    select r.id, p.code from iam.role r cross join (values ('INV_VIEW'), ('INV_ADJUST'), ('INV_ADJUST_APPROVE')) as p(code)
     where r.code in ('SUPER_ADMIN', 'FACTORY_MANAGER');
insert into iam.role_permission(role_id, permission_code)
    select r.id, 'INV_VIEW' from iam.role r where r.code = 'VIEWER';

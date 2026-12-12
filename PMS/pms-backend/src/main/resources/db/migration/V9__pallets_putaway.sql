-- Phase 2c-2: pallets (logistics overlay on the stock model), putaway tasks, label print log.
-- A pallet says WHICH stock sits together; quantities stay in the ledger/balances keyed by (warehouse, bin, item, lot, class).
create sequence inv.sscc_seq start 1;

create table inv.pallet (
    id               uuid primary key default gen_random_uuid(),
    created_at       timestamptz not null default now(),
    updated_at       timestamptz not null default now(),
    created_by       uuid,
    updated_by       uuid,
    version          bigint not null default 0,
    code             varchar(18) not null unique,           -- SSCC-18, the scannable identity
    factory_id       uuid not null,
    warehouse_id     uuid not null,
    bin_id           uuid,
    status           varchar(8) not null default 'OPEN' check (status in ('OPEN','CLOSED')),
    label_printed_at timestamptz,
    command_id       uuid unique
);
create index ix_pallet_warehouse on inv.pallet(warehouse_id, status);

create table inv.pallet_content (
    id              uuid primary key default gen_random_uuid(),
    pallet_id       uuid not null references inv.pallet(id),
    item_id         uuid not null references item.item(id),
    lot_id          uuid references inv.lot(id),
    lot_key         uuid not null default '00000000-0000-0000-0000-000000000000',
    inventory_class varchar(15) not null check (inventory_class in ('RAW','WIP','FG','REJECTED','SCRAP','PACKAGING','IN_TRANSIT_OUT')),
    qty             numeric(18,4) not null check (qty > 0),   -- item base unit
    serials         text[],
    unique (pallet_id, item_id, lot_key, inventory_class)
);
create index ix_pallet_content_item on inv.pallet_content(item_id);

create table inv.putaway_task (
    id              uuid primary key default gen_random_uuid(),
    created_at      timestamptz not null default now(),
    updated_at      timestamptz not null default now(),
    created_by      uuid,
    updated_by      uuid,
    version         bigint not null default 0,
    no              varchar(60) not null unique,
    factory_id      uuid not null,
    warehouse_id    uuid not null,
    pallet_id       uuid not null references inv.pallet(id),
    from_bin_id     uuid,
    to_bin_id       uuid not null,
    status          varchar(10) not null default 'OPEN' check (status in ('OPEN','DONE','CANCELLED')),
    assigned_to     uuid,
    command_id      uuid unique,
    done_command_id uuid unique,
    done_by         uuid,
    done_at         timestamptz
);
create unique index ux_putaway_one_open_per_pallet on inv.putaway_task(pallet_id) where status = 'OPEN';
create index ix_putaway_warehouse on inv.putaway_task(warehouse_id, status);

create table inv.pallet_movement (
    id               uuid primary key default gen_random_uuid(),
    pallet_id        uuid not null references inv.pallet(id),
    from_bin_id      uuid,
    to_bin_id        uuid,
    putaway_task_id  uuid references inv.putaway_task(id),
    at               timestamptz not null default now(),
    by               uuid,
    command_id       uuid
);

create table inv.label_print_log (
    id           uuid primary key default gen_random_uuid(),
    pallet_id    uuid not null references inv.pallet(id),
    requested_by uuid,
    requested_at timestamptz not null default now(),
    copies       int not null check (copies between 1 and 20),
    format       varchar(10) not null,
    command_id   uuid unique
);

insert into iam.permission(code, description) values
    ('INV_PALLET',  'Create pallets, edit their contents, close/reopen them and print labels (per warehouse scope)'),
    ('INV_PUTAWAY', 'Create, complete and cancel putaway tasks (per warehouse scope)');
insert into iam.role_permission(role_id, permission_code)
    select r.id, p.code from iam.role r cross join (values ('INV_PALLET'), ('INV_PUTAWAY')) as p(code)
     where r.code in ('SUPER_ADMIN', 'FACTORY_MANAGER');

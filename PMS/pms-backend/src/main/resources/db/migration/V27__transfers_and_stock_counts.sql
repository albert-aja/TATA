-- Phase 2c-3: Internal Transfers and Stock Counts (zero financial/valuation/tax columns per A5).

create table inv.transfer (
    id                uuid primary key default gen_random_uuid(),
    created_at        timestamptz not null default now(),
    updated_at        timestamptz not null default now(),
    created_by        uuid,
    updated_by        uuid,
    version           bigint not null default 0,
    no                varchar(60) not null unique,
    factory_id        uuid not null,
    from_warehouse_id uuid not null,
    to_warehouse_id   uuid not null,
    status            varchar(15) not null default 'DRAFT' check (status in ('DRAFT', 'POSTED', 'CANCELLED')),
    reason            varchar(300),
    command_id        uuid unique,
    post_command_id   uuid unique,
    posted_by         uuid,
    posted_at         timestamptz
);
create index ix_transfer_factory on inv.transfer(factory_id, status, created_at desc);
create index ix_transfer_wh on inv.transfer(from_warehouse_id, to_warehouse_id, status);

create table inv.transfer_line (
    id              uuid primary key default gen_random_uuid(),
    transfer_id     uuid not null references inv.transfer(id) on delete cascade,
    line_no         int not null check (line_no >= 1),
    item_id         uuid not null references item.item(id),
    from_bin_id     uuid,
    to_bin_id       uuid,
    lot_id          uuid references inv.lot(id),
    lot_no          varchar(60),
    inventory_class varchar(15) not null check (inventory_class in ('RAW','WIP','FG','REJECTED','SCRAP','PACKAGING','IN_TRANSIT_OUT')),
    qty             numeric(18, 4) not null check (qty > 0),
    uom             varchar(10) not null,
    serials         text[],
    unique (transfer_id, line_no)
);
create index ix_transfer_line_hdr on inv.transfer_line(transfer_id);

create table inv.stock_count (
    id              uuid primary key default gen_random_uuid(),
    created_at      timestamptz not null default now(),
    updated_at      timestamptz not null default now(),
    created_by      uuid,
    updated_by      uuid,
    version         bigint not null default 0,
    no              varchar(60) not null unique,
    factory_id      uuid not null,
    warehouse_id    uuid not null,
    bin_id          uuid,
    count_type      varchar(15) not null default 'CYCLE' check (count_type in ('CYCLE', 'FULL', 'SPOT')),
    status          varchar(15) not null default 'OPEN' check (status in ('OPEN', 'SUBMITTED', 'POSTED', 'REJECTED', 'CANCELLED')),
    reason          varchar(300),
    command_id      uuid unique,
    post_command_id uuid unique,
    submitted_by    uuid,
    approved_by     uuid,
    decided_at      timestamptz,
    decision_note   varchar(300)
);
create index ix_stock_count_wh on inv.stock_count(warehouse_id, status, created_at desc);

create table inv.stock_count_line (
    id              uuid primary key default gen_random_uuid(),
    stock_count_id  uuid not null references inv.stock_count(id) on delete cascade,
    line_no         int not null check (line_no >= 1),
    item_id         uuid not null references item.item(id),
    bin_id          uuid,
    lot_id          uuid references inv.lot(id),
    lot_no          varchar(60),
    inventory_class varchar(15) not null check (inventory_class in ('RAW','WIP','FG','REJECTED','SCRAP','PACKAGING','IN_TRANSIT_OUT')),
    system_qty      numeric(18, 4) not null default 0 check (system_qty >= 0),
    counted_qty     numeric(18, 4) check (counted_qty is null or counted_qty >= 0),
    variance_qty    numeric(18, 4),
    uom             varchar(10) not null,
    serials_counted text[],
    note            varchar(300),
    unique (stock_count_id, line_no)
);
create index ix_stock_count_line_hdr on inv.stock_count_line(stock_count_id);

insert into iam.permission(code, description) values
    ('INV_TRANSFER',      'Create, post, and cancel internal stock transfers within a factory'),
    ('INV_COUNT',         'Create stock counts, record physical counts, submit for approval, and cancel'),
    ('INV_COUNT_APPROVE', 'Approve or reject submitted stock counts (four-eyes; posts variance adjustments)');

insert into iam.role_permission(role_id, permission_code)
    select r.id, p.code
      from iam.role r
     cross join (values ('INV_TRANSFER'), ('INV_COUNT'), ('INV_COUNT_APPROVE')) as p(code)
     where r.code in ('SUPER_ADMIN', 'FACTORY_MANAGER');

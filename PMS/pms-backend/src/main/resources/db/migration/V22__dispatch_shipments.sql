-- Phase 5a: Dispatch & Shipments (docs/architecture/04-pms-database-design.md §6, 03 §4.7).
-- Zero price, valuation, transfer-price, tax, or accounting columns on shipments (A5).

do $$
declare
    cname text;
begin
    select c.conname into cname
      from pg_constraint c
      join pg_class t on t.oid = c.conrelid
      join pg_namespace n on n.oid = t.relnamespace
     where n.nspname = 'inv'
       and t.relname = 'pallet'
       and c.contype = 'c'
       and pg_get_constraintdef(c.oid) like '%status%';
    if cname is not null then
        execute format('alter table inv.pallet drop constraint %I', cname);
    end if;
end $$;

alter table inv.pallet alter column status type varchar(15);
alter table inv.pallet add constraint ck_pallet_status
    check (status in ('OPEN', 'CLOSED', 'STAGED', 'LOADED', 'DISPATCHED', 'CONSUMED'));

alter table inv.pallet_movement add column shipment_id uuid;

create table inv.ship_to_party (
    id                     uuid primary key default gen_random_uuid(),
    created_at             timestamptz not null default now(),
    updated_at             timestamptz not null default now(),
    created_by             uuid,
    updated_by             uuid,
    version                bigint not null default 0,
    type                   varchar(15) not null check (type in ('CUSTOMER', 'STORE', 'WAREHOUSE', 'OTHER')),
    code                   varchar(40) not null,
    name                   varchar(180) not null,
    address                varchar(400),
    legal_entity_ref       varchar(60),
    external_ref           varchar(100),
    integration_partner_id uuid,
    active                 boolean not null default true
);
create unique index ux_ship_to_party_code on inv.ship_to_party (upper(code));

create table inv.shipment (
    id                            uuid primary key default gen_random_uuid(),
    created_at                    timestamptz not null default now(),
    updated_at                    timestamptz not null default now(),
    created_by                    uuid,
    updated_by                    uuid,
    version                       bigint not null default 0,
    no                            varchar(60) not null unique,
    factory_id                    uuid not null,
    warehouse_id                  uuid not null,
    ship_to_party_id              uuid not null references inv.ship_to_party(id),
    from_legal_entity_id          uuid not null,
    from_legal_entity_ref         varchar(60) not null,
    to_legal_entity_ref           varchar(60),
    transfer_type                 varchar(25) not null
                                  check (transfer_type in ('INTERNAL_SAME_ENTITY', 'INTERCOMPANY', 'EXTERNAL_SALE')),
    transfer_type_overridden_by   uuid,
    transfer_type_override_reason varchar(300),
    status                        varchar(20) not null default 'DRAFT'
                                  check (status in ('DRAFT', 'PICKED', 'STAGED', 'LOADED', 'DISPATCHED',
                                                    'RECEIVED_PARTIAL', 'RECEIVED_FULL', 'CLOSED', 'CANCELLED')),
    carrier_ref                   varchar(120),
    vehicle_ref                   varchar(80),
    note                          varchar(500),
    correlation_id                uuid not null default gen_random_uuid(),
    dispatched_at                 timestamptz,
    dispatched_by                 uuid,
    intercompany_ack_by           uuid,
    intercompany_ack_at           timestamptz,
    intercompany_ack_note         varchar(300),
    closed_at                     timestamptz,
    closed_by                     uuid,
    command_id                    uuid unique,
    dispatch_command_id           uuid unique,
    receive_command_id            uuid unique
);
create index ix_shipment_wh_status on inv.shipment (warehouse_id, status, created_at desc);
create index ix_shipment_factory on inv.shipment (factory_id, status);

create table inv.shipment_pallet (
    id          uuid primary key default gen_random_uuid(),
    shipment_id uuid not null references inv.shipment(id) on delete cascade,
    pallet_id   uuid not null references inv.pallet(id),
    loaded_at   timestamptz,
    loaded_by   uuid,
    unique (shipment_id, pallet_id)
);

create table inv.shipment_line (
    id                   uuid primary key default gen_random_uuid(),
    shipment_id          uuid not null references inv.shipment(id) on delete cascade,
    line_no              int not null check (line_no > 0),
    shipment_pallet_id   uuid references inv.shipment_pallet(id),
    item_id              uuid not null references item.item(id),
    bin_id               uuid,
    lot_id               uuid references inv.lot(id),
    inventory_class      varchar(15) not null default 'FG' check (inventory_class in ('FG', 'RAW', 'PACKAGING')),
    qty                  numeric(18,4) not null check (qty > 0),
    uom                  varchar(10) not null,
    qty_base             numeric(18,4) not null check (qty_base > 0),
    received_qty_base    numeric(18,4) not null default 0 check (received_qty_base >= 0),
    dispatched_ledger_id uuid,
    in_transit_ledger_id uuid,
    unique (shipment_id, line_no)
);

create table inv.shipment_line_serial (
    shipment_line_id uuid not null references inv.shipment_line(id) on delete cascade,
    serial_no        varchar(100) not null,
    received         boolean not null default false,
    primary key (shipment_line_id, serial_no)
);

insert into iam.permission(code, description) values
    ('SHIP_VIEW',         'View ship-to parties and shipments (per warehouse/factory scope)'),
    ('SHIP_MANAGE',       'Manage ship-to parties (org-wide) and create, pick, stage, load, or cancel shipments'),
    ('SHIP_DISPATCH',     'Dispatch loaded shipments, confirm receipt, and close shipments (per warehouse scope)'),
    ('SHIP_INTERCOMPANY', 'Dispatch and acknowledge intercompany shipments across legal entities');

insert into iam.role_permission(role_id, permission_code)
    select r.id, p.code
      from iam.role r
      cross join (values ('SHIP_VIEW'), ('SHIP_MANAGE'), ('SHIP_DISPATCH'), ('SHIP_INTERCOMPANY')) as p(code)
     where r.code in ('SUPER_ADMIN', 'FACTORY_MANAGER');

insert into iam.role_permission(role_id, permission_code)
    select r.id, 'SHIP_VIEW' from iam.role r where r.code = 'VIEWER';

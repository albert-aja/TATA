-- V47__pms_integration_inbound_shipments.sql
-- Phase 6b: Optional PMS integration schema (legal entities, store/product linking,
-- partner outbox/inbox/delivery audit, inbound shipments, discrete stock_unit source trace).

create table if not exists legal_entity (
    id         uuid primary key default gen_random_uuid(),
    code       varchar(60)  not null unique,
    name       varchar(150) not null,
    active     boolean      not null default true,
    created_at timestamptz  not null default now(),
    updated_at timestamptz  not null default now(),
    created_by uuid,
    updated_by uuid
);

insert into legal_entity (id, code, name, active)
values ('00000000-0000-0000-0000-000000000001', 'DEFAULT', 'Default Legal Entity', true)
on conflict (code) do nothing;

alter table store
    add column if not exists legal_entity_id uuid references legal_entity (id)
        default '00000000-0000-0000-0000-000000000001';

update store
   set legal_entity_id = '00000000-0000-0000-0000-000000000001'
 where legal_entity_id is null;

alter table store
    alter column legal_entity_id set not null;

-- Additive source-trace columns on stock_unit (ADR-013 / A3: SMS manages discrete units only)
alter table stock_unit
    add column if not exists source_system               varchar(20),
    add column if not exists external_shipment_id        uuid,
    add column if not exists external_shipment_line_id   uuid,
    add column if not exists external_shipment_unit_index int,
    add column if not exists external_pallet_code        varchar(40),
    add column if not exists external_lot_no             varchar(60),
    add column if not exists external_serial_no          varchar(100),
    add column if not exists external_item_code          varchar(60),
    add column if not exists external_factory_ref        varchar(40);

create index if not exists idx_stock_unit_ext_shipment on stock_unit (external_shipment_id);
create index if not exists idx_stock_unit_ext_lot      on stock_unit (external_lot_no);
create index if not exists idx_stock_unit_ext_pallet   on stock_unit (external_pallet_code);
create unique index if not exists uq_stock_unit_ext_line_unit
    on stock_unit (external_shipment_line_id, external_shipment_unit_index)
    where external_shipment_line_id is not null;

create table if not exists integration_partner (
    id           uuid primary key default gen_random_uuid(),
    code         varchar(40)  not null unique,
    name         varchar(150) not null,
    partner_type varchar(30)  not null default 'PMS',
    base_url     varchar(300),
    secret_ref   varchar(100) not null,
    enabled      boolean      not null default false,
    created_at   timestamptz  not null default now(),
    updated_at   timestamptz  not null default now(),
    created_by   uuid,
    updated_by   uuid
);

create table if not exists integration_outbox_event (
    id                uuid primary key default gen_random_uuid(),
    event_id          uuid        not null unique,
    partner_code      varchar(40) not null,
    event_type        varchar(80) not null,
    event_version     int         not null default 1,
    aggregate_type    varchar(50) not null,
    aggregate_id      uuid        not null,
    aggregate_version int         not null default 1,
    correlation_id    uuid,
    payload           jsonb       not null,
    status            varchar(20) not null default 'PENDING',
    attempts          int         not null default 0,
    next_attempt_at   timestamptz not null default now(),
    last_error        text,
    sent_at           timestamptz,
    created_at        timestamptz not null default now()
);

create index if not exists idx_integ_outbox_poll
    on integration_outbox_event (status, next_attempt_at);

create table if not exists integration_inbox_event (
    event_id     uuid primary key,
    partner_id   uuid references integration_partner (id),
    event_type   varchar(80) not null,
    status       varchar(20) not null default 'PROCESSED',
    result_json  jsonb,
    received_at  timestamptz not null default now(),
    processed_at timestamptz
);

create table if not exists integration_delivery_log (
    id            uuid primary key default gen_random_uuid(),
    outbox_id     uuid not null references integration_outbox_event (id),
    partner_code  varchar(40),
    http_status   int,
    latency_ms    bigint,
    error_message text,
    attempted_at  timestamptz not null default now()
);

create index if not exists idx_integ_delivery_outbox on integration_delivery_log (outbox_id);

create table if not exists pms_product_link (
    id                   uuid primary key default gen_random_uuid(),
    status               varchar(20) not null default 'ACTIVE',
    valid_from           date,
    valid_to             date,
    producer_system      varchar(20) not null default 'PMS',
    producer_factory_ref varchar(40),
    producer_item_code   varchar(60) not null,
    producer_gtin        varchar(20),
    product_variant_id   uuid        not null references product_variant (id),
    store_id             uuid references store (id),
    qty_numerator        int         not null default 1 check (qty_numerator > 0),
    qty_denominator      int         not null default 1 check (qty_denominator > 0),
    serial_required      boolean     not null default false,
    lot_required         boolean     not null default false,
    priority             int         not null default 100,
    created_at           timestamptz not null default now(),
    updated_at           timestamptz not null default now(),
    created_by           uuid,
    updated_by           uuid
);

create index if not exists idx_pms_product_link_lookup
    on pms_product_link (status, producer_system, producer_item_code, priority);

create table if not exists pms_location_link (
    id              uuid primary key default gen_random_uuid(),
    status          varchar(20) not null default 'ACTIVE',
    producer_system varchar(20) not null default 'PMS',
    ship_to_code    varchar(60) not null,
    factory_ref     varchar(40),
    store_id        uuid        not null references store (id),
    created_at      timestamptz not null default now(),
    updated_at      timestamptz not null default now(),
    created_by      uuid,
    updated_by      uuid
);

create unique index if not exists uq_pms_location_link_active
    on pms_location_link (producer_system, upper(ship_to_code))
    where status = 'ACTIVE';

create table if not exists inbound_shipment (
    id                       uuid primary key default gen_random_uuid(),
    external_shipment_id     uuid        not null unique,
    external_shipment_no     varchar(60) not null,
    partner_id               uuid references integration_partner (id),
    partner_code             varchar(40) not null,
    factory_ref              varchar(40),
    ship_to_code             varchar(60) not null,
    ship_to_name             varchar(180),
    store_id                 uuid references store (id),
    status                   varchar(30) not null default 'EXPECTED',
    discrepancy_flag         varchar(40) not null default 'NONE',
    transfer_type            varchar(30) not null default 'INTERNAL_SAME_ENTITY',
    from_legal_entity_ref    varchar(60),
    to_legal_entity_ref      varchar(60),
    to_legal_entity_id       uuid references legal_entity (id),
    intercompany_acknowledged boolean    not null default false,
    carrier_ref              varchar(120),
    vehicle_ref              varchar(80),
    dispatched_at            timestamptz,
    external_receipt_no      varchar(80),
    received_by              uuid,
    received_at              timestamptz,
    correlation_id           uuid,
    notes                    text,
    created_at               timestamptz not null default now(),
    updated_at               timestamptz not null default now(),
    created_by               uuid,
    updated_by               uuid
);

create index if not exists idx_inbound_shipment_store_status
    on inbound_shipment (store_id, status);

create table if not exists inbound_shipment_line (
    id                  uuid primary key default gen_random_uuid(),
    inbound_shipment_id uuid           not null references inbound_shipment (id) on delete cascade,
    external_line_id    uuid           not null unique,
    line_no             int            not null,
    pms_item_code       varchar(60)    not null,
    gtin                varchar(20),
    lot_no              varchar(60),
    manufactured_at     timestamptz,
    expires_at          timestamptz,
    pallet_code         varchar(40),
    base_uom            varchar(20)    not null,
    base_qty            numeric(18, 4) not null,
    units_per_base_uom  numeric(18, 6) not null default 1,
    qty_expected        int            not null,
    qty_received        int            not null default 0,
    qty_rejected        int            not null default 0,
    variance_reason     varchar(60),
    product_variant_id  uuid references product_variant (id),
    product_link_id     uuid references pms_product_link (id),
    serial_required     boolean        not null default false,
    status              varchar(30)    not null default 'PENDING_MAPPING',
    created_at          timestamptz    not null default now(),
    updated_at          timestamptz    not null default now(),
    created_by          uuid,
    updated_by          uuid
);

create index if not exists idx_inbound_shipment_line_parent
    on inbound_shipment_line (inbound_shipment_id, line_no);

create table if not exists inbound_shipment_line_serial (
    id            uuid primary key default gen_random_uuid(),
    line_id       uuid         not null references inbound_shipment_line (id) on delete cascade,
    serial_no     varchar(100) not null,
    received      boolean      not null default false,
    stock_unit_id uuid references stock_unit (id),
    unique (line_id, serial_no)
);

-- Integration & inbound receiving permissions
insert into permission (id, code, description) values
    (gen_random_uuid(), 'PMS_INTEGRATION_VIEW',   'View PMS integration partners, outbox, links, and inbound shipments'),
    (gen_random_uuid(), 'PMS_INTEGRATION_MANAGE', 'Configure PMS integration partners, links, replay dead-letter events'),
    (gen_random_uuid(), 'INBOUND_RECEIPT_MANAGE', 'Inspect and receive/reject inbound factory shipments into store stock')
on conflict (code) do nothing;

insert into role_permission (id, role_id, permission_id)
select gen_random_uuid(), r.id, p.id
  from role r, permission p
 where r.code in ('OWNER', 'ADMIN')
   and p.code in ('PMS_INTEGRATION_VIEW', 'PMS_INTEGRATION_MANAGE')
on conflict do nothing;

insert into role_permission (id, role_id, permission_id)
select gen_random_uuid(), r.id, p.id
  from role r, permission p
 where r.code in ('OWNER', 'MANAGER', 'ADMIN')
   and p.code = 'INBOUND_RECEIPT_MANAGE'
on conflict do nothing;

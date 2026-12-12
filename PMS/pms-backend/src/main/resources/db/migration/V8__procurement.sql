-- Phase 2c-1: suppliers, purchase orders, goods receipts. Org ids (factory, warehouse, bin) are plain uuids validated through platform interfaces;
-- FKs only to item.* reference data. Stock is never written here: receipts post through InventoryPostingService.
create schema if not exists proc;

create table proc.supplier (
    id            uuid primary key default gen_random_uuid(),
    created_at    timestamptz not null default now(),
    updated_at    timestamptz not null default now(),
    created_by    uuid,
    updated_by    uuid,
    version       bigint not null default 0,
    code          varchar(30)  not null unique,
    name          varchar(150) not null,
    contact       varchar(200),
    payment_terms varchar(100),
    active        boolean not null default true
);

create table proc.purchase_order (
    id            uuid primary key default gen_random_uuid(),
    created_at    timestamptz not null default now(),
    updated_at    timestamptz not null default now(),
    created_by    uuid,
    updated_by    uuid,
    version       bigint not null default 0,
    no            varchar(60) not null unique,
    factory_id    uuid not null,
    supplier_id   uuid not null references proc.supplier(id),
    status        varchar(12) not null default 'DRAFT' check (status in ('DRAFT','SUBMITTED','APPROVED','PARTIAL','CLOSED','REJECTED','CANCELLED')),
    currency      varchar(3),
    expected_date date,
    note          varchar(300),
    submitted_by  uuid,
    approved_by   uuid,
    decided_at    timestamptz,
    decision_note varchar(300),
    command_id    uuid unique   -- client-generated Idempotency-Key of the create request
);
create index ix_po_factory on proc.purchase_order(factory_id, status);

create table proc.purchase_order_line (
    id           uuid primary key default gen_random_uuid(),
    po_id        uuid not null references proc.purchase_order(id),
    line_no      int  not null,
    item_id      uuid not null references item.item(id),
    qty          numeric(18,4) not null check (qty > 0),
    uom          varchar(10) not null,
    received_qty numeric(18,4) not null default 0 check (received_qty >= 0),   -- in the line's unit, for display (rounded)
    received_base numeric(18,4) not null default 0 check (received_base >= 0), -- in the item's base unit: the exact progress used for open quantity and completion
    unique (po_id, line_no)
);

create table proc.goods_receipt (
    id               uuid primary key default gen_random_uuid(),
    created_at       timestamptz not null default now(),
    updated_at       timestamptz not null default now(),
    created_by       uuid,
    updated_by       uuid,
    version          bigint not null default 0,
    no               varchar(60) not null unique,
    factory_id       uuid not null,
    warehouse_id     uuid not null,
    po_id            uuid references proc.purchase_order(id),
    supplier_id      uuid not null references proc.supplier(id),
    status           varchar(10) not null default 'DRAFT' check (status in ('DRAFT','POSTED','CANCELLED')),
    delivery_note_no varchar(60),
    posted_by        uuid,
    posted_at        timestamptz,
    command_id       uuid unique,   -- Idempotency-Key of the create request
    post_command_id  uuid unique    -- Idempotency-Key of the post request
);
create index ix_receipt_warehouse on proc.goods_receipt(warehouse_id, status);
create index ix_receipt_po on proc.goods_receipt(po_id);

create table proc.goods_receipt_line (
    id              uuid primary key default gen_random_uuid(),
    receipt_id      uuid not null references proc.goods_receipt(id),
    line_no         int  not null,
    po_line_id      uuid references proc.purchase_order_line(id),
    item_id         uuid not null references item.item(id),
    bin_id          uuid,
    lot_no          varchar(60),
    manufactured_at timestamptz,
    expires_at      timestamptz,
    qty             numeric(18,4) not null check (qty > 0),
    uom             varchar(10) not null,
    inventory_class varchar(15) not null default 'RAW' check (inventory_class in ('RAW','PACKAGING')),
    serials         text[],
    unique (receipt_id, line_no)
);

insert into iam.permission(code, description) values
    ('PROC_VIEW',    'View suppliers, purchase orders and goods receipts (per scope)'),
    ('PROC_MANAGE',  'Manage suppliers (org-wide) and create/submit/cancel/close purchase orders (per factory scope)'),
    ('PROC_APPROVE', 'Approve or reject purchase orders (per factory scope; never your own submission)'),
    ('INV_RECEIVE',  'Create, post and cancel goods receipts (per warehouse scope)');

insert into iam.role_permission(role_id, permission_code)
    select r.id, p.code from iam.role r cross join (values ('PROC_VIEW'), ('PROC_MANAGE'), ('PROC_APPROVE'), ('INV_RECEIVE')) as p(code)
     where r.code in ('SUPER_ADMIN', 'FACTORY_MANAGER');
insert into iam.role_permission(role_id, permission_code)
    select r.id, 'PROC_VIEW' from iam.role r where r.code = 'VIEWER';

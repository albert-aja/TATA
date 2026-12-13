-- Phase 4b: NCR, Rework Requests, Supplier Returns & Recall Foundation.
do $$
declare c text;
begin
    for c in
        select conname from pg_constraint
         where conrelid = 'inv.stock_ledger'::regclass
           and contype = 'c'
           and pg_get_constraintdef(oid) ilike '%movement_kind%'
    loop
        execute format('alter table inv.stock_ledger drop constraint %I', c);
    end loop;
end $$;

alter table inv.stock_ledger add constraint ck_stock_ledger_movement_kind
    check (movement_kind in ('ADJUST_IN','ADJUST_OUT','RECEIPT','PUTAWAY','TRANSFER_OUT','TRANSFER_IN',
        'ISSUE_TO_WO','RETURN_FROM_WO','CONSUME','OUTPUT','SCRAP','REJECT','COUNT_ADJUST',
        'DISPATCH_OUT','DISPATCH_CONFIRM','RETURN_TO_SUPPLIER'));

-- ------------------------------------------------------------ QC: NCR, Rework, Recall
create table qc.ncr (
    id            uuid primary key default gen_random_uuid(),
    created_at    timestamptz not null default now(),
    updated_at    timestamptz not null default now(),
    created_by    uuid,
    updated_by    uuid,
    version       bigint not null default 0,
    no            varchar(60)  not null unique,
    factory_id    uuid not null,
    inspection_id uuid references qc.inspection(id),
    item_id       uuid not null references item.item(id),
    lot_id        uuid,
    lot_no        varchar(60),
    qty           numeric(18,4) not null check (qty > 0),
    uom           varchar(10)  not null,
    title         varchar(200) not null,
    description   varchar(1000),
    disposition   varchar(25)  not null check (disposition in ('REWORK','SCRAP','USE_AS_IS','RETURN_TO_SUPPLIER')),
    status        varchar(15)  not null default 'OPEN' check (status in ('OPEN','SUBMITTED','APPROVED','CLOSED','CANCELLED')),
    submitted_by  uuid,
    submitted_at  timestamptz,
    approved_by   uuid,
    decided_at    timestamptz,
    decision_note varchar(500),
    closed_by     uuid,
    closed_at     timestamptz,
    closure_note  varchar(500),
    command_id    uuid unique
);
create index ix_qc_ncr_factory on qc.ncr (factory_id, status, created_at desc);
create index ix_qc_ncr_inspection on qc.ncr (inspection_id);

create table qc.rework_request (
    id              uuid primary key default gen_random_uuid(),
    created_at      timestamptz not null default now(),
    updated_at      timestamptz not null default now(),
    created_by      uuid,
    updated_by      uuid,
    version         bigint not null default 0,
    no              varchar(60) not null unique,
    ncr_id          uuid not null references qc.ncr(id),
    factory_id      uuid not null,
    wo_id           uuid,
    item_id         uuid not null references item.item(id),
    lot_id          uuid,
    lot_no          varchar(60),
    qty             numeric(18,4) not null check (qty > 0),
    uom             varchar(10) not null,
    instructions    varchar(1000),
    status          varchar(15) not null default 'OPEN' check (status in ('OPEN','IN_PROGRESS','COMPLETED','CANCELLED')),
    started_at      timestamptz,
    completed_at    timestamptz,
    completion_note varchar(500)
);
create index ix_qc_rework_factory on qc.rework_request (factory_id, status);
create index ix_qc_rework_ncr on qc.rework_request (ncr_id);

create table qc.recall (
    id                uuid primary key default gen_random_uuid(),
    created_at        timestamptz not null default now(),
    updated_at        timestamptz not null default now(),
    created_by        uuid,
    updated_by        uuid,
    version           bigint not null default 0,
    no                varchar(60)  not null unique,
    factory_id        uuid,
    status            varchar(25)  not null default 'OPEN' check (status in ('OPEN','ACTION_IN_PROGRESS','CLOSED')),
    severity          varchar(12)  not null check (severity in ('MINOR','MAJOR','CRITICAL')),
    reason            varchar(500) not null,
    scope_description varchar(1000),
    opened_by         uuid,
    opened_at         timestamptz not null default now(),
    closed_by         uuid,
    closed_at         timestamptz,
    closure_note      varchar(500),
    command_id        uuid unique
);
create index ix_qc_recall_status on qc.recall (status, opened_at desc);

create table qc.recall_subject (
    id           uuid primary key default gen_random_uuid(),
    recall_id    uuid not null references qc.recall(id) on delete cascade,
    subject_type varchar(15) not null check (subject_type in ('LOT','SERIAL','PALLET')),
    subject_id   uuid not null,
    subject_ref  varchar(120),
    unique (recall_id, subject_type, subject_id)
);

create table qc.recall_finding (
    id              uuid primary key default gen_random_uuid(),
    recall_id       uuid not null references qc.recall(id) on delete cascade,
    factory_id      uuid not null,
    location_type   varchar(15) not null check (location_type in ('WAREHOUSE','WO','PALLET','SHIPMENT','STORE_REF')),
    location_id     uuid not null,
    location_ref    varchar(120),
    item_id         uuid not null references item.item(id),
    lot_id          uuid,
    lot_no          varchar(60),
    qty             numeric(18,4) not null default 0 check (qty >= 0),
    status          varchar(15) not null default 'FOUND' check (status in ('FOUND','QUARANTINED','RETURNED','REPLACED','DISPOSED')),
    action_doc_type varchar(30),
    action_doc_id   uuid,
    note            varchar(500),
    updated_at      timestamptz not null default now()
);
create unique index ux_qc_recall_finding on qc.recall_finding (
    recall_id, location_type, location_id, item_id, coalesce(lot_id, '00000000-0000-0000-0000-000000000000'::uuid)
);

create table qc.recall_log (
    id        uuid primary key default gen_random_uuid(),
    recall_id uuid not null references qc.recall(id),
    at        timestamptz not null default now(),
    actor_id  uuid,
    event     varchar(30) not null,
    note      varchar(1000)
);
create index ix_qc_recall_log on qc.recall_log (recall_id, at asc);

create function qc.forbid_recall_log_mutation() returns trigger language plpgsql as $$
begin
    raise exception 'qc.recall_log is append-only';
end;
$$;

create trigger trg_recall_log_append_only
    before update or delete on qc.recall_log
    for each row execute function qc.forbid_recall_log_mutation();

-- ------------------------------------------------------------ Procurement: Supplier Returns (no pricing/finance fields)
create table proc.supplier_return (
    id                  uuid primary key default gen_random_uuid(),
    created_at          timestamptz not null default now(),
    updated_at          timestamptz not null default now(),
    created_by          uuid,
    updated_by          uuid,
    version             bigint not null default 0,
    no                  varchar(60) not null unique,
    factory_id          uuid not null,
    warehouse_id        uuid not null,
    supplier_id         uuid not null references proc.supplier(id),
    goods_receipt_id    uuid references proc.goods_receipt(id),
    po_id               uuid references proc.purchase_order(id),
    ncr_id              uuid,
    status              varchar(15) not null default 'DRAFT'
                        check (status in ('DRAFT','SUBMITTED','APPROVED','DISPATCHED','CLOSED','REJECTED','CANCELLED')),
    reason_code         varchar(40) not null,
    note                varchar(500),
    submitted_by        uuid,
    approved_by         uuid,
    decided_at          timestamptz,
    decision_note       varchar(500),
    dispatched_by       uuid,
    dispatched_at       timestamptz,
    closed_by           uuid,
    closed_at           timestamptz,
    command_id          uuid unique,
    dispatch_command_id uuid unique
);
create index ix_supplier_return_factory on proc.supplier_return (factory_id, status, created_at desc);

create table proc.supplier_return_line (
    id              uuid primary key default gen_random_uuid(),
    return_id       uuid not null references proc.supplier_return(id) on delete cascade,
    line_no         int not null check (line_no > 0),
    receipt_line_id uuid references proc.goods_receipt_line(id),
    item_id         uuid not null references item.item(id),
    bin_id          uuid,
    lot_id          uuid,
    lot_no          varchar(60),
    qty             numeric(18,4) not null check (qty > 0),
    uom             varchar(10) not null,
    inventory_class varchar(15) not null default 'RAW' check (inventory_class in ('RAW','PACKAGING','REJECTED')),
    disposition     varchar(15) not null default 'RETURN' check (disposition in ('RETURN','CREDIT_ONLY','REPLACE')),
    ledger_id       uuid,
    unique (return_id, line_no)
);

create table proc.supplier_return_serial (
    return_line_id uuid not null references proc.supplier_return_line(id) on delete cascade,
    serial_no      varchar(100) not null,
    primary key (return_line_id, serial_no)
);

-- ------------------------------------------------------------ Permissions
insert into iam.permission(code, description) values
    ('QC_NCR_MANAGE',    'Create, edit, submit, close and cancel NCRs and execute rework requests (per factory scope)'),
    ('QC_NCR_APPROVE',   'Approve or reject NCR dispositions (per factory scope; never your own submission)'),
    ('QC_RECALL_MANAGE', 'Open recalls, trace affected lots/serials/pallets, quarantine stock and close recalls');

insert into iam.role_permission(role_id, permission_code)
    select r.id, p.code from iam.role r cross join (values ('QC_NCR_MANAGE'), ('QC_NCR_APPROVE'), ('QC_RECALL_MANAGE')) as p(code)
     where r.code in ('SUPER_ADMIN', 'FACTORY_MANAGER');

-- V48__cost_snapshots_and_margin_analytics.sql
-- Phase 6c (ADR-018, doc 03 §4.9–§4.11):
-- Immutable PMS manufacturing cost snapshots, SMS opening/purchase cost basis,
-- insert-only margin recognition & adjustment ledger, configurable margin threshold policies,
-- and backend-owned price approval cases.
-- Neither SMS nor PMS acts as a banking/payment app; commercial margins stay strictly retail analytics.

create or replace function fn_reject_immutable_row_mutation()
returns trigger
language plpgsql
as $$
begin
    raise exception 'Table % is insert-only; UPDATE and DELETE are forbidden', tg_table_name;
end;
$$;

-- 1. Immutable manufacturing cost snapshots published by PMS (SMS never calculates manufacturing cost)
create table if not exists mfg_cost_snapshot (
    id                         uuid primary key default gen_random_uuid(),
    event_id                   uuid           not null unique,
    source_system              varchar(20)    not null default 'PMS',
    source_cost_ref            uuid           not null,
    cost_version               int            not null check (cost_version >= 1),
    cost_type                  varchar(20)    not null check (cost_type in ('STANDARD', 'ACTUAL')),
    record_kind                varchar(20)    not null check (record_kind in ('REVISION', 'FINAL', 'CORRECTION')),
    scope                      varchar(20)    not null check (scope in ('ITEM', 'LOT', 'UNIT')),
    legal_entity_ref           varchar(60),
    factory_ref                varchar(40),
    pms_item_code              varchar(60),
    gtin                       varchar(20),
    lot_no                     varchar(60),
    serial_no                  varchar(100),
    manufactured_at            timestamptz,
    base_uom                   varchar(20)    not null,
    currency                   char(3)        not null,
    cost_per_base_uom          numeric(18, 6) not null check (cost_per_base_uom >= 0),
    qty_basis                  numeric(18, 4),
    reporting_currency         char(3),
    reporting_cost_per_base_uom numeric(18, 6),
    fx_rate_ref                varchar(60),
    effective_from             date,
    standard_revision_ref      uuid,
    supersedes_version         int,
    reason_code                varchar(60),
    variance_total             numeric(18, 6),
    content_hash               varchar(64)    not null,
    published_at               timestamptz    not null default now(),
    received_at                timestamptz    not null default now()
);

create unique index if not exists uq_mfg_cost_snapshot_ref_ver_serial
    on mfg_cost_snapshot (source_cost_ref, cost_version, coalesce(serial_no, ''));

create index if not exists idx_mfg_cost_lookup
    on mfg_cost_snapshot (cost_type, factory_ref, pms_item_code, lot_no, effective_from desc);

drop trigger if exists trg_mfg_cost_snapshot_immutable on mfg_cost_snapshot;
create trigger trg_mfg_cost_snapshot_immutable
    before update or delete on mfg_cost_snapshot
    for each row execute function fn_reject_immutable_row_mutation();

create table if not exists mfg_cost_snapshot_element (
    id                   uuid primary key default gen_random_uuid(),
    snapshot_id          uuid           not null references mfg_cost_snapshot (id),
    cost_element         varchar(30)    not null,
    amount_per_base_uom  numeric(18, 6) not null
);

create index if not exists idx_mfg_cost_element_snapshot on mfg_cost_snapshot_element (snapshot_id);

drop trigger if exists trg_mfg_cost_element_immutable on mfg_cost_snapshot_element;
create trigger trg_mfg_cost_element_immutable
    before update or delete on mfg_cost_snapshot_element
    for each row execute function fn_reject_immutable_row_mutation();

create table if not exists mfg_cost_reconciliation_alert (
    id              uuid primary key default gen_random_uuid(),
    partner_code    varchar(40),
    source_cost_ref uuid,
    cost_version    int,
    factory_ref     varchar(40),
    alert_type      varchar(40) not null check (alert_type in ('COST_MISSING', 'COST_VERSION_BEHIND', 'COST_HASH_MISMATCH', 'COST_NOT_FINALIZED', 'VERSION_GAP')),
    details         text,
    status          varchar(20) not null default 'OPEN' check (status in ('OPEN', 'RESOLVED')),
    detected_at     timestamptz not null default now(),
    resolved_at     timestamptz
);

create index if not exists idx_mfg_cost_alert_status on mfg_cost_reconciliation_alert (status, detected_at desc);

-- 2. SMS opening cost entries (maker != checker; manufactured origin stays ESTIMATED until PMS transition)
create table if not exists opening_cost_entry (
    id                 uuid primary key default gen_random_uuid(),
    stock_unit_id      uuid references stock_unit (id),
    factory_ref        varchar(40),
    pms_item_code      varchar(60),
    lot_no             varchar(60),
    product_variant_id uuid           not null references product_variant (id),
    qty                int            not null default 1 check (qty >= 1),
    amount_per_unit    numeric(18, 6) not null check (amount_per_unit >= 0),
    currency           char(3)        not null default 'IDR',
    cost_origin        varchar(20)    not null default 'PURCHASED' check (cost_origin in ('PURCHASED', 'MANUFACTURED')),
    cost_status        varchar(20)    not null check (cost_status in ('KNOWN', 'ESTIMATED')),
    estimate_basis     varchar(40)    check (estimate_basis in ('STANDARD_COST', 'OPENING_ESTIMATE', 'MANUAL_ESTIMATE')),
    as_of              date           not null default current_date,
    evidence_ref       varchar(200),
    reason             varchar(200)   not null,
    entered_by         uuid           not null,
    entered_at         timestamptz    not null default now(),
    approved_by        uuid,
    approved_at        timestamptz,
    state              varchar(20)    not null default 'DRAFT' check (state in ('DRAFT', 'APPROVED', 'REJECTED')),
    constraint chk_opening_known_evidence check (cost_status <> 'KNOWN' or evidence_ref is not null),
    constraint chk_opening_est_basis check (cost_status <> 'ESTIMATED' or estimate_basis is not null),
    constraint chk_opening_zero_declared check (amount_per_unit > 0 or reason = 'ZERO_COST_DECLARED'),
    constraint chk_opening_maker_checker check (approved_by is null or approved_by <> entered_by)
);

create index if not exists idx_opening_cost_lookup on opening_cost_entry (state, product_variant_id, stock_unit_id);

-- 3. Insert-only transition audit when PMS publishes a confident match for an opening-cost lot/unit
create table if not exists cost_basis_transition (
    id                    uuid primary key default gen_random_uuid(),
    stock_unit_id         uuid references stock_unit (id),
    factory_ref           varchar(40),
    pms_item_code         varchar(60),
    lot_no                varchar(60),
    from_opening_entry_id uuid        not null references opening_cost_entry (id),
    to_snapshot_id        uuid        not null references mfg_cost_snapshot (id),
    match_type            varchar(30) not null check (match_type in ('EXACT_AUTO', 'MANUAL_APPROVED')),
    approved_by           uuid,
    reason                varchar(250) not null,
    transitioned_at       timestamptz not null default now()
);

drop trigger if exists trg_cost_basis_transition_immutable on cost_basis_transition;
create trigger trg_cost_basis_transition_immutable
    before update or delete on cost_basis_transition
    for each row execute function fn_reject_immutable_row_mutation();

-- 4. Expected purchase cost reference (SMS-owned commercial input for price approval)
create table if not exists purchase_cost_reference (
    id                 uuid primary key default gen_random_uuid(),
    product_variant_id uuid           not null references product_variant (id),
    supplier_id        uuid references supplier (id),
    unit_cost          numeric(18, 6) not null check (unit_cost >= 0),
    currency           char(3)        not null default 'IDR',
    effective_from     date           not null default current_date,
    source             varchar(30)    not null check (source in ('PO_ITEM', 'SUPPLIER_QUOTE', 'MANUAL')),
    source_ref         varchar(100),
    status             varchar(20)    not null default 'DRAFT' check (status in ('DRAFT', 'SUBMITTED', 'APPROVED', 'SUPERSEDED')),
    prepared_by        uuid           not null,
    approved_by        uuid,
    approved_at        timestamptz,
    content_hash       varchar(64)    not null,
    created_at         timestamptz    not null default now(),
    constraint chk_purchase_ref_maker_checker check (approved_by is null or approved_by <> prepared_by)
);

-- 5. Insert-only commercial margin ledger (created on delivery/pickup handover; restated via supersedes_id)
create table if not exists margin_record (
    id                       uuid primary key default gen_random_uuid(),
    stock_unit_id            uuid           not null references stock_unit (id),
    lot_ref                  varchar(120),
    sales_order_item_id      uuid           not null references sales_order_item (id),
    seller_legal_entity_id   uuid           not null references legal_entity (id),
    store_id                 uuid           not null references store (id),
    recorded_at              timestamptz    not null default now(),
    recognition_event        varchar(30)    not null check (recognition_event in ('DELIVERY_DELIVERED', 'PICKUP_HANDOVER', 'RESTATEMENT')),
    cost_origin              varchar(20)    not null check (cost_origin in ('PURCHASED', 'MANUFACTURED')),
    cost_type                varchar(20)    not null check (cost_type in ('ACQUISITION', 'STANDARD', 'ACTUAL', 'OPENING', 'NONE')),
    cost_status              varchar(20)    not null check (cost_status in ('KNOWN', 'ESTIMATED', 'PENDING', 'UNKNOWN')),
    estimate_basis           varchar(40),
    cost_snapshot_id         uuid references mfg_cost_snapshot (id),
    cost_snapshot_version    int,
    opening_cost_entry_id    uuid references opening_cost_entry (id),
    receipt_item_id          uuid references purchase_receipt_item (id),
    cost_amount              numeric(18, 6),
    cost_currency            char(3),
    reporting_currency       char(3)        not null default 'IDR',
    fx_rate_ref              varchar(60),
    fx_rate                  numeric(18, 6),
    price_list_version_id    uuid references price_list_version (id),
    gross_price              numeric(14, 2) not null,
    adjustments              jsonb          not null default '[]'::jsonb,
    financing_component      numeric(14, 2) not null default 0,
    net_price                numeric(14, 2) not null,
    price_currency           char(3)        not null default 'IDR',
    fulfillment_ref          uuid           not null,
    return_ref               uuid,
    price_approval_case_id   uuid,
    price_approval_line_id   uuid,
    gross_margin_amount      numeric(14, 2),
    gross_margin_pct         numeric(10, 4),
    markup_pct               numeric(10, 4),
    calculation_version      varchar(20)    not null default 'v1',
    calculated_by            varchar(20)    not null default 'SYSTEM' check (calculated_by in ('SYSTEM', 'USER')),
    supersedes_id            uuid references margin_record (id),
    adjustment_reason        varchar(40)
);

create unique index if not exists uq_margin_record_first
    on margin_record (fulfillment_ref, stock_unit_id)
    where supersedes_id is null;

create index if not exists idx_margin_record_store_status
    on margin_record (store_id, cost_status, recorded_at desc);

drop trigger if exists trg_margin_record_immutable on margin_record;
create trigger trg_margin_record_immutable
    before update or delete on margin_record
    for each row execute function fn_reject_immutable_row_mutation();

-- 6. Configurable margin threshold policies & bands (metric = GROSS_MARGIN_PCT)
create table if not exists margin_threshold_policy (
    id              uuid primary key default gen_random_uuid(),
    name            varchar(120) not null,
    scope_type      varchar(20)  not null check (scope_type in ('GLOBAL', 'STORE', 'CATEGORY', 'BRAND', 'VARIANT')),
    scope_ref       uuid,
    cost_origin     varchar(20)  not null default 'ANY' check (cost_origin in ('ANY', 'PURCHASED', 'MANUFACTURED', 'ASSEMBLED')),
    metric          varchar(30)  not null default 'GROSS_MARGIN_PCT',
    on_unknown_cost varchar(30)  not null default 'REQUIRE_APPROVAL' check (on_unknown_cost in ('REQUIRE_APPROVAL', 'BLOCK')),
    effective_from  date         not null default current_date,
    status          varchar(20)  not null default 'DRAFT' check (status in ('DRAFT', 'SUBMITTED', 'APPROVED', 'SUPERSEDED')),
    version         int          not null default 1,
    precedence      int          not null default 100,
    prepared_by     uuid         not null,
    approved_by     uuid,
    approved_at     timestamptz,
    content_hash    varchar(64)  not null,
    created_at      timestamptz  not null default now(),
    constraint chk_policy_maker_checker check (approved_by is null or approved_by <> prepared_by)
);

create table if not exists margin_threshold_band (
    id            uuid primary key default gen_random_uuid(),
    policy_id     uuid        not null references margin_threshold_policy (id) on delete cascade,
    band_no       int         not null,
    lower_pct     numeric(10, 4),
    upper_pct     numeric(10, 4),
    action        varchar(30) not null check (action in ('PASS', 'WARN', 'REQUIRE_APPROVAL', 'BLOCK')),
    workflow_code varchar(60),
    unique (policy_id, band_no)
);

-- 7. Backend-owned Price Approval Cases (frozen inputs + append-only event audit)
create table if not exists price_approval_case (
    id                     uuid primary key default gen_random_uuid(),
    case_no                varchar(60)  not null unique,
    sales_order_id         uuid         not null references sales_order (id),
    seller_legal_entity_id uuid         not null references legal_entity (id),
    store_id               uuid         not null references store (id),
    status                 varchar(30)  not null default 'PENDING' check (status in ('PENDING', 'APPROVED', 'REJECTED', 'REVALIDATION_REQUIRED', 'EXPIRED', 'SUPERSEDED')),
    trigger_reasons        text[]       not null default '{}',
    workflow_code          varchar(60),
    approval_request_id    uuid references approval_request (id),
    evaluation_no          int          not null default 1,
    valid_until            timestamptz  not null,
    supersedes_case_id     uuid references price_approval_case (id),
    submitted_by           uuid         not null,
    submitted_at           timestamptz  not null default now(),
    decided_at             timestamptz
);

create index if not exists idx_price_approval_case_so on price_approval_case (sales_order_id, status);

create table if not exists price_approval_line (
    id                        uuid primary key default gen_random_uuid(),
    case_id                   uuid           not null references price_approval_case (id),
    evaluation_no             int            not null,
    sales_order_item_id       uuid           not null references sales_order_item (id),
    product_variant_id        uuid           not null references product_variant (id),
    qty                       int            not null,
    payment_term_months       int            not null,
    reference_price           numeric(14, 2) not null,
    final_price               numeric(14, 2) not null,
    financing_component       numeric(14, 2) not null default 0,
    product_net_price         numeric(14, 2) not null,
    price_currency            char(3)        not null default 'IDR',
    price_list_ref            varchar(120),
    cost_basis_kind           varchar(30)    not null check (cost_basis_kind in ('UNIT_ACTUAL', 'PURCHASED_EXPECTED', 'MANUFACTURED_STANDARD', 'ASSEMBLED_DERIVED', 'NONE')),
    cost_amount               numeric(18, 6),
    cost_currency             char(3),
    cost_status               varchar(20)    not null,
    cost_source_ref           uuid,
    cost_source_version       int,
    cost_effective_date       date,
    stock_unit_refs           jsonb,
    gross_margin_amount       numeric(14, 2),
    gross_margin_pct          numeric(10, 4),
    markup_pct                numeric(10, 4),
    threshold_policy_id       uuid references margin_threshold_policy (id),
    threshold_policy_version  int,
    band_no                   int,
    line_result               varchar(30)    not null check (line_result in ('PASS', 'WARN', 'REQUIRE_APPROVAL', 'BLOCK')),
    reasons                   jsonb          not null default '[]'::jsonb,
    inputs_hash               varchar(64)    not null
);

drop trigger if exists trg_price_approval_line_immutable on price_approval_line;
create trigger trg_price_approval_line_immutable
    before update or delete on price_approval_line
    for each row execute function fn_reject_immutable_row_mutation();

create table if not exists price_approval_event (
    id          uuid primary key default gen_random_uuid(),
    case_id     uuid        not null references price_approval_case (id),
    seq         int         not null,
    event_type  varchar(40) not null check (event_type in ('SUBMITTED', 'EVALUATED', 'STEP_DECIDED', 'APPROVED', 'REJECTED', 'REVALIDATED_OK', 'REVALIDATION_REQUIRED', 'EXPIRED', 'SUPERSEDED', 'OVERRIDE_APPLIED', 'RELEASE_BLOCKED')),
    actor_id    uuid,
    at          timestamptz not null default now(),
    details     jsonb       not null default '{}'::jsonb,
    inputs_hash varchar(64) not null
);

drop trigger if exists trg_price_approval_event_immutable on price_approval_event;
create trigger trg_price_approval_event_immutable
    before update or delete on price_approval_event
    for each row execute function fn_reject_immutable_row_mutation();

-- 8. Granular cost & margin permissions — explicitly OWNER only (ADR-018 §15.6)
insert into permission (id, code, description) values
    (gen_random_uuid(), 'COST_VIEW',            'View stock unit cost basis, provenance, and PMS cost snapshots'),
    (gen_random_uuid(), 'MARGIN_VIEW',          'View realized margin records and price-approval margin metrics'),
    (gen_random_uuid(), 'COST_MANAGE',          'Create opening cost entries and purchase cost references'),
    (gen_random_uuid(), 'MARGIN_POLICY_MANAGE', 'Configure margin threshold policies and bands'),
    (gen_random_uuid(), 'COST_APPROVE',         'Approve opening costs, purchase cost references, and margin threshold policies'),
    (gen_random_uuid(), 'MARGIN_ANALYZE',       'View commercial profitability analytics across origins, stores, and entities'),
    (gen_random_uuid(), 'MARGIN_OVERRIDE',      'Override BLOCK margin threshold bands and revalidation failures with reason')
on conflict (code) do nothing;

insert into role_permission (id, role_id, permission_id)
select gen_random_uuid(), r.id, p.id
  from role r, permission p
 where r.code = 'OWNER'
   and p.code in (
       'COST_VIEW',
       'MARGIN_VIEW',
       'COST_MANAGE',
       'MARGIN_POLICY_MANAGE',
       'COST_APPROVE',
       'MARGIN_ANALYZE',
       'MARGIN_OVERRIDE'
   )
on conflict do nothing;

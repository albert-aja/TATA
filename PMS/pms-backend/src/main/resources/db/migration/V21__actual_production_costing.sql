-- Phase 4e: Actual production costing, completeness checklist, adjustments, and variance (ADR-018).
-- Append-only cost ledger and immutable FINAL production cost snapshots.

create table cost.cost_ledger (
    id                          uuid primary key default gen_random_uuid(),
    occurred_at                 timestamptz not null default now(),
    factory_id                  uuid not null,
    legal_entity_id             uuid not null,
    item_id                     uuid not null references item.item(id),
    lot_id                      uuid,
    movement_ledger_id          uuid,
    wo_id                       uuid,
    source_ref                  varchar(120),
    qty                         numeric(18,6) not null,
    unit_cost                   numeric(18,6) not null check (unit_cost >= 0),
    amount                      numeric(18,6) not null,
    currency                    char(3) not null default 'IDR',
    reporting_currency          char(3),
    reporting_amount            numeric(18,6),
    fx_rate_ref                 varchar(60),
    cost_element                varchar(15) not null check (cost_element in ('MATERIAL', 'LABOR', 'MACHINE', 'OVERHEAD', 'SCRAP')),
    inventory_state             varchar(10) not null check (inventory_state in ('RAW', 'WIP', 'FG', 'SCRAP')),
    cost_rate_id                uuid references cost.cost_rate(id),
    overhead_allocation_rule_id uuid references cost.overhead_allocation_rule(id),
    note                        varchar(300),
    created_by                  uuid
);
create index ix_cost_ledger_wo on cost.cost_ledger (wo_id, occurred_at);
create index ix_cost_ledger_factory on cost.cost_ledger (factory_id, occurred_at desc);
create unique index ux_cost_ledger_wo_source on cost.cost_ledger (wo_id, source_ref) where source_ref is not null;

create function cost.forbid_cost_ledger_mutation() returns trigger language plpgsql as $$
begin
    raise exception 'cost.cost_ledger is append-only';
end;
$$;

create trigger trg_cost_ledger_append_only
    before update or delete on cost.cost_ledger
    for each row execute function cost.forbid_cost_ledger_mutation();

create table cost.production_cost (
    id                   uuid primary key default gen_random_uuid(),
    created_at           timestamptz not null default now(),
    updated_at           timestamptz not null default now(),
    created_by           uuid,
    updated_by           uuid,
    version              bigint not null default 0,
    wo_id                uuid not null,
    wo_no                varchar(40) not null,
    factory_id           uuid not null,
    legal_entity_id      uuid not null,
    item_id              uuid not null references item.item(id),
    lot_id               uuid,
    lot_no               varchar(60),
    scope                varchar(10) not null default 'LOT' check (scope in ('LOT', 'UNIT')),
    qty_good             numeric(18,4) not null default 0 check (qty_good >= 0),
    base_uom             varchar(10) not null,
    currency             char(3) not null default 'IDR',
    reporting_currency   char(3),
    reporting_amount     numeric(18,6),
    fx_rate_ref          varchar(60),
    standard_revision_id uuid references cost.standard_cost_revision(id),
    cost_version         int not null default 1 check (cost_version > 0),
    status               varchar(15) not null default 'PROVISIONAL' check (status in ('PROVISIONAL', 'FINAL', 'SUPERSEDED')),
    supersedes_id        uuid references cost.production_cost(id),
    adjustment_id        uuid,
    total_amount         numeric(18,6) not null default 0 check (total_amount >= 0),
    cost_per_base_uom    numeric(18,6) not null default 0 check (cost_per_base_uom >= 0),
    content_hash         varchar(64),
    manufactured_at      timestamptz,
    finalized_at         timestamptz,
    finalized_by         uuid,
    published_at         timestamptz
);
create unique index ux_prod_cost_wo_lot_ver
    on cost.production_cost (wo_id, coalesce(lot_id, '00000000-0000-0000-0000-000000000000'::uuid), cost_version);
create index ix_prod_cost_factory_status on cost.production_cost (factory_id, status, updated_at desc);

create function cost.guard_production_cost_immutability() returns trigger language plpgsql as $$
begin
    if old.status <> 'PROVISIONAL' then
        if tg_op = 'DELETE' then
            raise exception 'Cannot delete non-provisional production_cost %', old.id;
        end if;
        if new.wo_id is distinct from old.wo_id
           or new.wo_no is distinct from old.wo_no
           or new.factory_id is distinct from old.factory_id
           or new.legal_entity_id is distinct from old.legal_entity_id
           or new.item_id is distinct from old.item_id
           or new.lot_id is distinct from old.lot_id
           or new.lot_no is distinct from old.lot_no
           or new.scope is distinct from old.scope
           or new.qty_good is distinct from old.qty_good
           or new.base_uom is distinct from old.base_uom
           or new.currency is distinct from old.currency
           or new.standard_revision_id is distinct from old.standard_revision_id
           or new.cost_version is distinct from old.cost_version
           or new.supersedes_id is distinct from old.supersedes_id
           or new.adjustment_id is distinct from old.adjustment_id
           or new.total_amount is distinct from old.total_amount
           or new.cost_per_base_uom is distinct from old.cost_per_base_uom
           or new.content_hash is distinct from old.content_hash
           or new.manufactured_at is distinct from old.manufactured_at
           or new.finalized_at is distinct from old.finalized_at
           or new.finalized_by is distinct from old.finalized_by then
            raise exception 'FINAL/SUPERSEDED production_cost % values are immutable', old.id;
        end if;
    end if;
    return coalesce(new, old);
end;
$$;

create trigger trg_prod_cost_final_immutable
    before update or delete on cost.production_cost
    for each row execute function cost.guard_production_cost_immutability();

create table cost.production_cost_element (
    id                          uuid primary key default gen_random_uuid(),
    production_cost_id          uuid not null references cost.production_cost(id) on delete cascade,
    cost_element                varchar(15) not null check (cost_element in ('MATERIAL', 'LABOR', 'MACHINE', 'OVERHEAD', 'SCRAP')),
    amount_total                numeric(18,6) not null,
    amount_per_base_uom         numeric(18,6) not null,
    cost_rate_id                uuid references cost.cost_rate(id),
    overhead_allocation_rule_id uuid references cost.overhead_allocation_rule(id)
);

create function cost.guard_prod_element_immutability() returns trigger language plpgsql as $$
declare
    parent_status varchar(15);
begin
    select status into parent_status from cost.production_cost where id = coalesce(new.production_cost_id, old.production_cost_id);
    if parent_status is not null and parent_status <> 'PROVISIONAL' then
        raise exception 'Elements of non-provisional production_cost are immutable';
    end if;
    return coalesce(new, old);
end;
$$;

create trigger trg_prod_cost_el_immutable
    before insert or update or delete on cost.production_cost_element
    for each row execute function cost.guard_prod_element_immutability();

create table cost.production_cost_unit (
    id                 uuid primary key default gen_random_uuid(),
    production_cost_id uuid not null references cost.production_cost(id) on delete cascade,
    serial_no          varchar(100) not null,
    unit_cost          numeric(18,6) not null check (unit_cost >= 0),
    unique (production_cost_id, serial_no)
);

create function cost.guard_prod_unit_immutability() returns trigger language plpgsql as $$
declare
    parent_status varchar(15);
begin
    select status into parent_status from cost.production_cost where id = coalesce(new.production_cost_id, old.production_cost_id);
    if parent_status is not null and parent_status <> 'PROVISIONAL' then
        raise exception 'Unit rows of non-provisional production_cost are immutable';
    end if;
    return coalesce(new, old);
end;
$$;

create trigger trg_prod_cost_unit_immutable
    before insert or update or delete on cost.production_cost_unit
    for each row execute function cost.guard_prod_unit_immutability();

create table cost.production_cost_completeness (
    id                 uuid primary key default gen_random_uuid(),
    production_cost_id uuid not null references cost.production_cost(id) on delete cascade,
    component          varchar(30) not null
                       check (component in ('MATERIAL_RECONCILED', 'LABOR_POSTED', 'MACHINE_POSTED', 'OVERHEAD_ALLOCATED', 'SCRAP_RECORDED')),
    state              varchar(15) not null default 'PENDING' check (state in ('PENDING', 'COMPLETE', 'WAIVED')),
    waived_by          uuid,
    waive_reason       varchar(500),
    checked_at         timestamptz not null default now(),
    unique (production_cost_id, component)
);

create table cost.cost_adjustment (
    id                           uuid primary key default gen_random_uuid(),
    created_at                   timestamptz not null default now(),
    updated_at                   timestamptz not null default now(),
    created_by                   uuid,
    updated_by                   uuid,
    version                      bigint not null default 0,
    production_cost_id           uuid not null references cost.production_cost(id),
    factory_id                   uuid not null,
    status                       varchar(15) not null default 'DRAFT' check (status in ('DRAFT', 'SUBMITTED', 'APPROVED', 'REJECTED')),
    reason_code                  varchar(40) not null,
    reason_text                  varchar(500) not null,
    element_deltas               jsonb not null,
    prepared_by                  uuid,
    submitted_at                 timestamptz,
    approved_by                  uuid,
    approved_at                  timestamptz,
    rejection_reason             varchar(500),
    resulting_production_cost_id uuid references cost.production_cost(id),
    resulting_cost_version       int
);
create index ix_cost_adjustment_factory on cost.cost_adjustment (factory_id, status, created_at desc);

create table cost.production_variance (
    id                   uuid primary key default gen_random_uuid(),
    production_cost_id   uuid not null references cost.production_cost(id) on delete cascade,
    standard_revision_id uuid not null references cost.standard_cost_revision(id),
    cost_element         varchar(15) not null check (cost_element in ('MATERIAL', 'LABOR', 'MACHINE', 'OVERHEAD', 'SCRAP')),
    variance_type        varchar(30) not null
                         check (variance_type in ('MATERIAL_PRICE', 'MATERIAL_USAGE', 'LABOR_RATE', 'LABOR_EFFICIENCY', 'OVERHEAD_SPENDING', 'OVERHEAD_VOLUME', 'SCRAP')),
    standard_amount      numeric(18,6) not null,
    actual_amount        numeric(18,6) not null,
    variance_amount      numeric(18,6) not null,
    favourable           boolean not null
);
create index ix_cost_variance_prod on cost.production_variance (production_cost_id);

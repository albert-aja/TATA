-- Phase 4d: Manufacturing costing foundation (ADR-018).
-- Operational costing only: rates, overhead pools/rules, standard cost series/revisions/elements, and immutable lifecycle history.
-- Removes legacy item.standard_cost and introduces item.cost_granularity.

alter table item.item drop column standard_cost;
alter table item.item add column cost_granularity varchar(10) not null default 'LOT'
    check (cost_granularity in ('LOT', 'UNIT'));

create schema if not exists cost;

create table cost.lifecycle_history (
    id          uuid primary key default gen_random_uuid(),
    entity_type varchar(30) not null check (entity_type in ('COST_RATE', 'OVERHEAD_RULE', 'STANDARD_REVISION')),
    entity_id   uuid not null,
    from_status varchar(15),
    to_status   varchar(15) not null,
    actor       uuid,
    at          timestamptz not null default now(),
    reason      varchar(500)
);
create index ix_cost_lifecycle_entity on cost.lifecycle_history (entity_type, entity_id, at);

create function cost.forbid_lifecycle_mutation() returns trigger language plpgsql as $$
begin
    raise exception 'cost.lifecycle_history is append-only';
end;
$$;

create trigger trg_cost_lifecycle_append_only
    before update or delete on cost.lifecycle_history
    for each row execute function cost.forbid_lifecycle_mutation();

create table cost.cost_rate (
    id               uuid primary key default gen_random_uuid(),
    created_at       timestamptz not null default now(),
    updated_at       timestamptz not null default now(),
    created_by       uuid,
    updated_by       uuid,
    version          bigint not null default 0,
    factory_id       uuid not null,
    legal_entity_id  uuid not null,
    rate_type        varchar(15) not null check (rate_type in ('LABOR', 'MACHINE')),
    workstation_id   uuid,
    rate_per_hour    numeric(18,6) not null check (rate_per_hour >= 0),
    currency         char(3) not null default 'IDR',
    effective_from   date not null,
    status           varchar(15) not null default 'DRAFT'
                     check (status in ('DRAFT', 'SUBMITTED', 'APPROVED', 'EFFECTIVE', 'SUPERSEDED')),
    content_hash     varchar(64),
    prepared_by      uuid,
    submitted_at     timestamptz,
    approved_by      uuid,
    approved_at      timestamptz,
    rejection_reason varchar(500)
);
create unique index ux_cost_rate_effective
    on cost.cost_rate (factory_id, rate_type, coalesce(workstation_id, '00000000-0000-0000-0000-000000000000'::uuid), effective_from)
    where status in ('SUBMITTED', 'APPROVED', 'EFFECTIVE', 'SUPERSEDED');
create index ix_cost_rate_lookup on cost.cost_rate (factory_id, rate_type, effective_from desc);

create function cost.guard_cost_rate_immutability() returns trigger language plpgsql as $$
begin
    if old.status <> 'DRAFT' then
        if tg_op = 'DELETE' then
            raise exception 'Cannot delete non-draft cost_rate %', old.id;
        end if;
        if new.factory_id is distinct from old.factory_id
           or new.legal_entity_id is distinct from old.legal_entity_id
           or new.rate_type is distinct from old.rate_type
           or new.workstation_id is distinct from old.workstation_id
           or new.rate_per_hour is distinct from old.rate_per_hour
           or new.currency is distinct from old.currency
           or new.effective_from is distinct from old.effective_from
           or new.content_hash is distinct from old.content_hash
           or new.prepared_by is distinct from old.prepared_by then
            raise exception 'Submitted/approved cost_rate % values are immutable', old.id;
        end if;
    end if;
    return coalesce(new, old);
end;
$$;

create trigger trg_cost_rate_immutable
    before update or delete on cost.cost_rate
    for each row execute function cost.guard_cost_rate_immutability();

create table cost.overhead_pool (
    id              uuid primary key default gen_random_uuid(),
    created_at      timestamptz not null default now(),
    updated_at      timestamptz not null default now(),
    created_by      uuid,
    updated_by      uuid,
    version         bigint not null default 0,
    factory_id      uuid not null,
    legal_entity_id uuid not null,
    code            varchar(40) not null,
    name            varchar(150) not null,
    active          boolean not null default true
);
create unique index ux_cost_overhead_pool_code on cost.overhead_pool (factory_id, upper(code));

create table cost.overhead_allocation_rule (
    id                  uuid primary key default gen_random_uuid(),
    created_at          timestamptz not null default now(),
    updated_at          timestamptz not null default now(),
    created_by          uuid,
    updated_by          uuid,
    version             bigint not null default 0,
    pool_id             uuid not null references cost.overhead_pool(id),
    rule_no             int not null check (rule_no > 0),
    allocation_basis    varchar(25) not null
                        check (allocation_basis in ('LABOR_HOURS', 'MACHINE_HOURS', 'PRODUCTION_QTY', 'DIRECT_LABOR_COST', 'DIRECT_MATERIAL_COST')),
    rate_per_basis_unit numeric(18,6) not null check (rate_per_basis_unit >= 0),
    currency            char(3) not null default 'IDR',
    effective_from      date not null,
    status              varchar(15) not null default 'DRAFT'
                        check (status in ('DRAFT', 'SUBMITTED', 'APPROVED', 'EFFECTIVE', 'SUPERSEDED')),
    content_hash        varchar(64),
    prepared_by         uuid,
    submitted_at        timestamptz,
    approved_by         uuid,
    approved_at         timestamptz,
    rejection_reason    varchar(500),
    unique (pool_id, rule_no)
);
create unique index ux_cost_overhead_rule_effective
    on cost.overhead_allocation_rule (pool_id, effective_from)
    where status in ('SUBMITTED', 'APPROVED', 'EFFECTIVE', 'SUPERSEDED');

create function cost.guard_overhead_rule_immutability() returns trigger language plpgsql as $$
begin
    if old.status <> 'DRAFT' then
        if tg_op = 'DELETE' then
            raise exception 'Cannot delete non-draft overhead_allocation_rule %', old.id;
        end if;
        if new.pool_id is distinct from old.pool_id
           or new.rule_no is distinct from old.rule_no
           or new.allocation_basis is distinct from old.allocation_basis
           or new.rate_per_basis_unit is distinct from old.rate_per_basis_unit
           or new.currency is distinct from old.currency
           or new.effective_from is distinct from old.effective_from
           or new.content_hash is distinct from old.content_hash
           or new.prepared_by is distinct from old.prepared_by then
            raise exception 'Submitted/approved overhead_allocation_rule % values are immutable', old.id;
        end if;
    end if;
    return coalesce(new, old);
end;
$$;

create trigger trg_cost_overhead_rule_immutable
    before update or delete on cost.overhead_allocation_rule
    for each row execute function cost.guard_overhead_rule_immutability();

create table cost.standard_cost_series (
    id              uuid primary key default gen_random_uuid(),
    created_at      timestamptz not null default now(),
    updated_at      timestamptz not null default now(),
    created_by      uuid,
    updated_by      uuid,
    version         bigint not null default 0,
    item_id         uuid not null references item.item(id),
    factory_id      uuid not null,
    legal_entity_id uuid not null,
    base_uom        varchar(10) not null,
    currency        char(3) not null default 'IDR',
    unique (item_id, factory_id)
);

create table cost.standard_cost_revision (
    id                   uuid primary key default gen_random_uuid(),
    created_at           timestamptz not null default now(),
    updated_at           timestamptz not null default now(),
    created_by           uuid,
    updated_by           uuid,
    version              bigint not null default 0,
    series_id            uuid not null references cost.standard_cost_series(id),
    revision_no          int not null check (revision_no > 0),
    status               varchar(15) not null default 'DRAFT'
                         check (status in ('DRAFT', 'SUBMITTED', 'APPROVED', 'EFFECTIVE', 'SUPERSEDED')),
    kind                 varchar(15) not null default 'REVISION'
                         check (kind in ('REVISION', 'CORRECTION')),
    costing_basis        varchar(15) not null default 'MANUFACTURED'
                         check (costing_basis in ('MANUFACTURED', 'ASSEMBLED')),
    corrects_revision_id uuid references cost.standard_cost_revision(id),
    reason               varchar(500),
    effective_from       date not null,
    bom_version_id       uuid,
    routing_version_id   uuid,
    lot_size_basis       numeric(18,4) not null default 1 check (lot_size_basis > 0),
    total_per_base_uom   numeric(18,6) not null default 0 check (total_per_base_uom >= 0),
    reporting_currency   char(3),
    reporting_amount     numeric(18,6),
    fx_rate_ref          varchar(60),
    content_hash         varchar(64),
    prepared_by          uuid,
    submitted_at         timestamptz,
    approved_by          uuid,
    approved_at          timestamptz,
    published_at         timestamptz,
    rejection_reason     varchar(500),
    unique (series_id, revision_no),
    check (kind <> 'CORRECTION' or corrects_revision_id is not null)
);
create index ix_cost_std_rev_lookup on cost.standard_cost_revision (series_id, effective_from desc, revision_no desc);

create function cost.guard_standard_revision_immutability() returns trigger language plpgsql as $$
begin
    if old.status <> 'DRAFT' then
        if tg_op = 'DELETE' then
            raise exception 'Cannot delete non-draft standard_cost_revision %', old.id;
        end if;
        if new.series_id is distinct from old.series_id
           or new.revision_no is distinct from old.revision_no
           or new.kind is distinct from old.kind
           or new.costing_basis is distinct from old.costing_basis
           or new.corrects_revision_id is distinct from old.corrects_revision_id
           or new.effective_from is distinct from old.effective_from
           or new.bom_version_id is distinct from old.bom_version_id
           or new.routing_version_id is distinct from old.routing_version_id
           or new.lot_size_basis is distinct from old.lot_size_basis
           or new.total_per_base_uom is distinct from old.total_per_base_uom
           or new.reporting_currency is distinct from old.reporting_currency
           or new.reporting_amount is distinct from old.reporting_amount
           or new.fx_rate_ref is distinct from old.fx_rate_ref
           or new.content_hash is distinct from old.content_hash
           or new.prepared_by is distinct from old.prepared_by then
            raise exception 'Submitted/approved standard_cost_revision % values are immutable', old.id;
        end if;
    end if;
    return coalesce(new, old);
end;
$$;

create trigger trg_cost_std_rev_immutable
    before update or delete on cost.standard_cost_revision
    for each row execute function cost.guard_standard_revision_immutability();

create table cost.standard_cost_element (
    id                          uuid primary key default gen_random_uuid(),
    revision_id                 uuid not null references cost.standard_cost_revision(id) on delete cascade,
    line_no                     int not null check (line_no > 0),
    cost_element                varchar(15) not null check (cost_element in ('MATERIAL', 'LABOR', 'MACHINE', 'OVERHEAD')),
    component_item_id           uuid references item.item(id),
    rtg_operation_ref           varchar(120),
    cost_rate_id                uuid references cost.cost_rate(id),
    overhead_allocation_rule_id uuid references cost.overhead_allocation_rule(id),
    qty_per_base                numeric(18,6) not null check (qty_per_base >= 0),
    unit_price_or_rate          numeric(18,6) not null check (unit_price_or_rate >= 0),
    price_source                varchar(25) not null
                                check (price_source in ('MOVING_AVG', 'LAST_PURCHASE', 'MANUAL', 'RATE', 'OVERHEAD_RULE', 'COMPONENT_STANDARD')),
    amount_per_base_uom         numeric(18,6) not null check (amount_per_base_uom >= 0),
    unique (revision_id, line_no)
);

create function cost.guard_standard_element_immutability() returns trigger language plpgsql as $$
declare
    rev_status varchar(15);
begin
    select status into rev_status from cost.standard_cost_revision where id = coalesce(new.revision_id, old.revision_id);
    if rev_status is not null and rev_status <> 'DRAFT' then
        raise exception 'Elements of non-draft standard_cost_revision are immutable';
    end if;
    return coalesce(new, old);
end;
$$;

create trigger trg_cost_std_el_immutable
    before insert or update or delete on cost.standard_cost_element
    for each row execute function cost.guard_standard_element_immutability();

-- Cost permissions (ADR-018 §11): granted initially to SUPER_ADMIN only; no factory role receives them by default.
insert into iam.permission(code, description) values
    ('COST_VIEW',             'View standard costs, rates, overhead rules, actual costs, and breakdowns (per factory scope)'),
    ('COST_RATE_MANAGE',      'Create, edit, and submit labor and machine cost rates (per factory scope)'),
    ('COST_OVERHEAD_CONFIG',  'Create and edit overhead pools and submit allocation rules (per factory scope)'),
    ('COST_STD_PREPARE',      'Prepare, edit, roll up, and submit standard cost revisions and corrections (per factory scope)'),
    ('COST_STD_APPROVE',      'Approve or reject submitted rates, overhead rules, and standard cost revisions (maker-checker)'),
    ('COST_ADJUST',           'Prepare post-finalization production cost adjustments (per factory scope)'),
    ('COST_ADJUST_APPROVE',   'Approve or reject post-finalization production cost adjustments (maker-checker)'),
    ('COST_ACTUAL_FINALIZE',  'Finalize actual production cost on closed work orders (per factory scope)'),
    ('COST_ANALYZE',          'View production variance and cost analytics (per factory scope)'),
    ('COST_OVERRIDE',         'Waive production cost completeness requirements with audited reason');

insert into iam.role_permission(role_id, permission_code)
    select r.id, p.code
      from iam.role r
      cross join (values
          ('COST_VIEW'),
          ('COST_RATE_MANAGE'),
          ('COST_OVERHEAD_CONFIG'),
          ('COST_STD_PREPARE'),
          ('COST_STD_APPROVE'),
          ('COST_ADJUST'),
          ('COST_ADJUST_APPROVE'),
          ('COST_ACTUAL_FINALIZE'),
          ('COST_ANALYZE'),
          ('COST_OVERRIDE')
      ) as p(code)
     where r.code = 'SUPER_ADMIN';

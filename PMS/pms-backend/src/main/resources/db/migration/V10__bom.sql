-- Bill of materials (docs/architecture/04-pms-database-design.md §5, Phase 3a). Global masters, versioned, approval-gated.
create schema if not exists bom;

create table bom.bom (
    id                 uuid primary key default gen_random_uuid(),
    created_at         timestamptz not null default now(),
    updated_at         timestamptz not null default now(),
    created_by         uuid,
    updated_by         uuid,
    version            bigint not null default 0,
    item_id            uuid not null references item.item(id),
    status             varchar(10) not null default 'ACTIVE' check (status in ('ACTIVE','ARCHIVED')),
    current_version_id uuid
);
create unique index ux_bom_item on bom.bom (item_id);

create table bom.bom_version (
    id             uuid primary key default gen_random_uuid(),
    created_at     timestamptz not null default now(),
    updated_at     timestamptz not null default now(),
    created_by     uuid,
    updated_by     uuid,
    version        bigint not null default 0,
    bom_id         uuid not null references bom.bom(id),
    version_no     int not null check (version_no > 0),
    status         varchar(12) not null default 'DRAFT' check (status in ('DRAFT','IN_REVIEW','APPROVED','SUPERSEDED','RETIRED')),
    base_qty       numeric(18,4) not null check (base_qty > 0),
    base_uom       varchar(10) not null references item.uom(code),
    yield_pct      numeric(7,4) not null default 100 check (yield_pct > 0 and yield_pct <= 100),
    change_note    varchar(500),
    submitted_by   uuid,
    approved_by    uuid,
    decided_at     timestamptz,
    decision_note  varchar(500),
    unique (bom_id, version_no)
);
alter table bom.bom add constraint fk_bom_current_version foreign key (current_version_id) references bom.bom_version(id);
create unique index ux_bom_one_open_version on bom.bom_version (bom_id) where status in ('DRAFT','IN_REVIEW');
create unique index ux_bom_one_approved_version on bom.bom_version (bom_id) where status = 'APPROVED';

create table bom.bom_line (
    id                uuid primary key default gen_random_uuid(),
    bom_version_id    uuid not null references bom.bom_version(id),
    line_no           int not null check (line_no > 0),
    component_item_id uuid not null references item.item(id),
    qty_per_base      numeric(18,6) not null check (qty_per_base > 0),
    uom               varchar(10) not null references item.uom(code),
    scrap_pct         numeric(7,4) not null default 0 check (scrap_pct >= 0 and scrap_pct < 100),
    issue_method      varchar(10) not null default 'MANUAL' check (issue_method in ('MANUAL','BACKFLUSH')),
    is_optional       boolean not null default false,
    note              varchar(300),
    unique (bom_version_id, line_no),
    unique (bom_version_id, component_item_id)
);

-- Approved (and later) versions are immutable: lines are frozen, the header may only move APPROVED→SUPERSEDED/RETIRED.
create function bom.forbid_frozen_line_change() returns trigger language plpgsql as $$
declare v_status text;
begin
    select status into v_status from bom.bom_version where id = coalesce(new.bom_version_id, old.bom_version_id);
    if v_status in ('APPROVED','SUPERSEDED','RETIRED') then
        raise exception 'BOM version is % and cannot be changed', v_status using errcode = 'P0001';
    end if;
    return coalesce(new, old);
end $$;
create trigger trg_bom_line_frozen before insert or update or delete on bom.bom_line
    for each row execute function bom.forbid_frozen_line_change();

create function bom.forbid_frozen_version_change() returns trigger language plpgsql as $$
begin
    if tg_op = 'DELETE' then
        if old.status <> 'DRAFT' then
            raise exception 'Only a DRAFT BOM version can be deleted' using errcode = 'P0001';
        end if;
        return old;
    end if;
    if old.status in ('APPROVED','SUPERSEDED','RETIRED') then
        if not ((old.status = 'APPROVED' and new.status in ('SUPERSEDED','RETIRED'))
             or (old.status = 'SUPERSEDED' and new.status = 'RETIRED')) then
            raise exception 'BOM version is % and cannot be changed', old.status using errcode = 'P0001';
        end if;
        if new.base_qty <> old.base_qty or new.base_uom <> old.base_uom or new.yield_pct <> old.yield_pct
           or new.version_no <> old.version_no or new.bom_id <> old.bom_id
           or new.change_note is distinct from old.change_note then
            raise exception 'BOM version content is frozen' using errcode = 'P0001';
        end if;
    end if;
    return new;
end $$;
create trigger trg_bom_version_frozen before update or delete on bom.bom_version
    for each row execute function bom.forbid_frozen_version_change();

insert into iam.permission(code, description) values
    ('BOM_VIEW',    'View bills of material and their versions'),
    ('BOM_MANAGE',  'Create and edit BOM drafts, submit for review (organization-wide)'),
    ('BOM_APPROVE', 'Approve, reject or retire BOM versions (organization-wide; never your own submission)');

insert into iam.role_permission(role_id, permission_code)
    select r.id, p.code from iam.role r cross join (values ('BOM_VIEW'), ('BOM_MANAGE'), ('BOM_APPROVE')) as p(code)
     where r.code = 'SUPER_ADMIN';
insert into iam.role_permission(role_id, permission_code)
    select r.id, 'BOM_VIEW' from iam.role r where r.code in ('FACTORY_MANAGER', 'VIEWER');

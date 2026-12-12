-- Routing (docs/architecture/04-pms-database-design.md §5, Phase 3b). Global, versioned, approval-gated; factories bind workstations per operation.
create schema if not exists rtg;

create table rtg.routing (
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
create unique index ux_routing_item on rtg.routing (item_id);

create table rtg.routing_version (
    id            uuid primary key default gen_random_uuid(),
    created_at    timestamptz not null default now(),
    updated_at    timestamptz not null default now(),
    created_by    uuid,
    updated_by    uuid,
    version       bigint not null default 0,
    routing_id    uuid not null references rtg.routing(id),
    version_no    int not null check (version_no > 0),
    status        varchar(12) not null default 'DRAFT' check (status in ('DRAFT','IN_REVIEW','APPROVED','SUPERSEDED','RETIRED')),
    change_note   varchar(500),
    submitted_by  uuid,
    approved_by   uuid,
    decided_at    timestamptz,
    decision_note varchar(500),
    unique (routing_id, version_no)
);
alter table rtg.routing add constraint fk_routing_current_version foreign key (current_version_id) references rtg.routing_version(id);
create unique index ux_routing_one_open_version on rtg.routing_version (routing_id) where status in ('DRAFT','IN_REVIEW');
create unique index ux_routing_one_approved_version on rtg.routing_version (routing_id) where status = 'APPROVED';

create table rtg.routing_operation (
    id                uuid primary key default gen_random_uuid(),
    routing_version_id uuid not null references rtg.routing_version(id),
    seq               int not null check (seq > 0),
    name              varchar(150) not null,
    workstation_type  varchar(40) not null,
    setup_min         numeric(10,2) not null default 0 check (setup_min >= 0),
    run_min_per_unit  numeric(12,4) not null default 0 check (run_min_per_unit >= 0),
    qc_required       boolean not null default false,
    description       varchar(300),
    unique (routing_version_id, seq)
);

-- Factory data: which workstation performs an operation. Stays editable after approval (the operation itself is frozen).
create table rtg.operation_assignment (
    id                   uuid primary key default gen_random_uuid(),
    created_at           timestamptz not null default now(),
    updated_at           timestamptz not null default now(),
    created_by           uuid,
    updated_by           uuid,
    routing_operation_id uuid not null references rtg.routing_operation(id),
    factory_id           uuid not null,
    workstation_id       uuid not null,
    unique (routing_operation_id, factory_id)
);

create function rtg.forbid_frozen_operation_change() returns trigger language plpgsql as $$
declare v_status text;
begin
    select status into v_status from rtg.routing_version where id = coalesce(new.routing_version_id, old.routing_version_id);
    if v_status in ('APPROVED','SUPERSEDED','RETIRED') then
        raise exception 'Routing version is % and cannot be changed', v_status using errcode = 'P0001';
    end if;
    return coalesce(new, old);
end $$;
create trigger trg_routing_operation_frozen before insert or update or delete on rtg.routing_operation
    for each row execute function rtg.forbid_frozen_operation_change();

create function rtg.forbid_frozen_version_change() returns trigger language plpgsql as $$
begin
    if tg_op = 'DELETE' then
        if old.status <> 'DRAFT' then
            raise exception 'Only a DRAFT routing version can be deleted' using errcode = 'P0001';
        end if;
        return old;
    end if;
    if old.status in ('APPROVED','SUPERSEDED','RETIRED') then
        if not ((old.status = 'APPROVED' and new.status in ('SUPERSEDED','RETIRED'))
             or (old.status = 'SUPERSEDED' and new.status = 'RETIRED')) then
            raise exception 'Routing version is % and cannot be changed', old.status using errcode = 'P0001';
        end if;
        if new.version_no <> old.version_no or new.routing_id <> old.routing_id or new.change_note is distinct from old.change_note then
            raise exception 'Routing version content is frozen' using errcode = 'P0001';
        end if;
    end if;
    return new;
end $$;
create trigger trg_routing_version_frozen before update or delete on rtg.routing_version
    for each row execute function rtg.forbid_frozen_version_change();

insert into iam.permission(code, description) values
    ('ROUTING_VIEW',    'View routings and their versions'),
    ('ROUTING_MANAGE',  'Create and edit routing drafts, submit for review (organization-wide)'),
    ('ROUTING_APPROVE', 'Approve, reject or retire routing versions (organization-wide; never your own submission)'),
    ('ROUTING_ASSIGN',  'Assign factory workstations to routing operations (per factory scope)');

insert into iam.role_permission(role_id, permission_code)
    select r.id, p.code from iam.role r cross join (values ('ROUTING_VIEW'), ('ROUTING_MANAGE'), ('ROUTING_APPROVE'), ('ROUTING_ASSIGN')) as p(code)
     where r.code = 'SUPER_ADMIN';
insert into iam.role_permission(role_id, permission_code)
    select r.id, p.code from iam.role r cross join (values ('ROUTING_VIEW'), ('ROUTING_ASSIGN')) as p(code) where r.code = 'FACTORY_MANAGER';
insert into iam.role_permission(role_id, permission_code)
    select r.id, 'ROUTING_VIEW' from iam.role r where r.code = 'VIEWER';

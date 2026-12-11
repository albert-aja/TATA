-- Item master (docs/architecture/04-pms-database-design.md §4). Items are global masters; stock and activation are factory-scoped.
create schema if not exists item;

create table item.uom (
    code      varchar(10) primary key,
    name      varchar(60) not null,
    dimension varchar(10) not null check (dimension in ('COUNT','MASS','LENGTH','VOLUME','PACK'))
);

insert into item.uom(code, name, dimension) values
    ('PCS','Piece','COUNT'), ('SET','Set','COUNT'), ('BOX','Box','PACK'), ('CTN','Carton','PACK'),
    ('PLT','Pallet','PACK'), ('ROLL','Roll','COUNT'), ('SHEET','Sheet','COUNT'),
    ('KG','Kilogram','MASS'), ('G','Gram','MASS'),
    ('M','Metre','LENGTH'), ('CM','Centimetre','LENGTH'),
    ('L','Litre','VOLUME'), ('ML','Millilitre','VOLUME');

create table item.category (
    id         uuid primary key default gen_random_uuid(),
    created_at timestamptz not null default now(),
    updated_at timestamptz not null default now(),
    created_by uuid,
    updated_by uuid,
    version    bigint not null default 0,
    code       varchar(40)  not null,
    name       varchar(150) not null,
    parent_id  uuid references item.category(id),
    active     boolean not null default true
);
create unique index ux_category_code on item.category (upper(code));

create table item.item (
    id                 uuid primary key default gen_random_uuid(),
    created_at         timestamptz not null default now(),
    updated_at         timestamptz not null default now(),
    created_by         uuid,
    updated_by         uuid,
    version            bigint not null default 0,
    code               varchar(40)  not null,
    name               varchar(200) not null,
    kind               varchar(15)  not null check (kind in ('RAW_MATERIAL','PACKAGING','SEMI_FINISHED','FINISHED_GOOD','CONSUMABLE','BY_PRODUCT')),
    category_id        uuid references item.category(id),
    base_uom           varchar(10)  not null references item.uom(code),
    is_lot_tracked     boolean not null default false,
    is_serial_tracked  boolean not null default false,
    lot_policy         jsonb,
    serial_policy      jsonb,
    shelf_life_days    int check (shelf_life_days is null or shelf_life_days > 0),
    gtin               varchar(14),
    is_purchased       boolean not null default false,
    is_manufactured    boolean not null default false,
    is_sold_externally boolean not null default false,
    standard_cost      numeric(18,4) check (standard_cost is null or standard_cost >= 0),
    status             varchar(10) not null default 'ACTIVE' check (status in ('ACTIVE','INACTIVE')),
    attributes         jsonb not null default '{}'::jsonb
);
create unique index ux_item_code on item.item (upper(code));

create table item.uom_conversion (
    id         uuid primary key default gen_random_uuid(),
    created_at timestamptz not null default now(),
    updated_at timestamptz not null default now(),
    created_by uuid,
    updated_by uuid,
    version    bigint not null default 0,
    item_id    uuid references item.item(id),
    from_uom   varchar(10) not null references item.uom(code),
    to_uom     varchar(10) not null references item.uom(code),
    factor     numeric(18,6) not null check (factor > 0),
    check (from_uom <> to_uom)
);
create unique index ux_uom_conversion on item.uom_conversion (coalesce(item_id, '00000000-0000-0000-0000-000000000000'::uuid), from_uom, to_uom);

insert into item.uom_conversion(from_uom, to_uom, factor) values ('KG','G',1000), ('M','CM',100), ('L','ML',1000);

-- factory_id and default_warehouse_id are plain ids: org data is validated through platform interfaces, not FKs.
create table item.item_factory (
    id                   uuid primary key default gen_random_uuid(),
    created_at           timestamptz not null default now(),
    updated_at           timestamptz not null default now(),
    created_by           uuid,
    updated_by           uuid,
    version              bigint not null default 0,
    item_id              uuid not null references item.item(id),
    factory_id           uuid not null,
    active               boolean not null default true,
    default_warehouse_id uuid,
    reorder_point        numeric(18,4) check (reorder_point is null or reorder_point >= 0),
    safety_stock         numeric(18,4) check (safety_stock is null or safety_stock >= 0),
    unique (item_id, factory_id)
);

insert into iam.permission(code, description) values
    ('ITEM_VIEW',   'View the item master (units, categories, items)'),
    ('ITEM_MANAGE', 'Create/edit the item master (organization-wide) and activate items in a factory (factory scope)');

insert into iam.role_permission(role_id, permission_code)
    select r.id, p.code from iam.role r cross join (values ('ITEM_VIEW'), ('ITEM_MANAGE')) as p(code) where r.code = 'SUPER_ADMIN';
insert into iam.role_permission(role_id, permission_code)
    select r.id, 'ITEM_VIEW' from iam.role r where r.code in ('FACTORY_MANAGER', 'VIEWER');

-- Phase 3e-4: factory-scoped in-app notifications with read/unread tracking and unread deduplication.

create schema if not exists notif;

create table notif.notification (
    id           uuid primary key default gen_random_uuid(),
    recipient_id uuid not null,
    factory_id   uuid,
    type         varchar(40) not null,
    title        varchar(200) not null,
    body         varchar(1000) not null,
    entity_type  varchar(40),
    entity_id    uuid,
    dedup_key    varchar(200),
    read_at      timestamptz,
    created_at   timestamptz not null default now()
);
create index ix_notif_recipient on notif.notification(recipient_id, read_at, created_at desc);
create unique index uq_notif_unread_dedup on notif.notification(recipient_id, dedup_key)
    where read_at is null and dedup_key is not null;

insert into iam.permission(code, description) values
    ('NOTIF_VIEW', 'View and acknowledge personal in-app notifications scoped to granted factories');

insert into iam.role_permission(role_id, permission_code)
    select r.id, 'NOTIF_VIEW'
      from iam.role r
     where r.code in ('SUPER_ADMIN', 'FACTORY_MANAGER', 'VIEWER');

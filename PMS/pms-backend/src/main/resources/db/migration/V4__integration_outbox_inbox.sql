-- Dormant integration plumbing (docs/architecture/03-integration-contracts.md §6, 04 §11).
-- Nothing here talks to another system; delivery only happens when pms.integration.enabled=true and a partner is enabled.
create schema if not exists integ;

create table integ.integration_partner (
    id                 uuid primary key default gen_random_uuid(),
    created_at         timestamptz not null default now(),
    updated_at         timestamptz not null default now(),
    created_by         uuid,
    updated_by         uuid,
    version            bigint not null default 0,
    code               varchar(40)  not null unique,
    type               varchar(30)  not null,
    base_url           varchar(300),
    enabled            boolean not null default false,
    auth_mode          varchar(30),
    secret_ref         varchar(100),
    supported_versions varchar(100)
);

create table integ.outbox_event (
    id                uuid primary key default gen_random_uuid(),
    event_id          uuid         not null unique,
    event_type        varchar(100) not null,
    event_version     int          not null,
    aggregate_type    varchar(60)  not null,
    aggregate_id      uuid         not null,
    aggregate_version bigint       not null,
    correlation_id    uuid,
    partner_id        uuid references integ.integration_partner(id),
    payload           jsonb        not null,
    status            varchar(10)  not null default 'PENDING' check (status in ('PENDING','SENT','FAILED','DEAD')),
    attempts          int          not null default 0,
    next_attempt_at   timestamptz  not null default now(),
    last_error        varchar(500),
    created_at        timestamptz  not null default now(),
    sent_at           timestamptz
);
create index ix_outbox_due on integ.outbox_event(status, next_attempt_at);

create table integ.inbox_event (
    event_id     uuid primary key,
    partner_id   uuid references integ.integration_partner(id),
    event_type   varchar(100) not null,
    received_at  timestamptz not null default now(),
    status       varchar(10) not null default 'PROCESSED' check (status in ('PROCESSED')),
    processed_at timestamptz,
    result       jsonb
);

create table integ.delivery_log (
    id             uuid primary key default gen_random_uuid(),
    outbox_id      uuid not null references integ.outbox_event(id),
    attempt_no     int  not null,
    at             timestamptz not null default now(),
    http_status    int,
    latency_ms     bigint,
    error          varchar(500),
    payload_sha256 varchar(64)
);

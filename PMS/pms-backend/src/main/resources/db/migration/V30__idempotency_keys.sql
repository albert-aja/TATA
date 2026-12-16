create table if not exists platform.idempotency_key (
    id              uuid primary key,
    operation       varchar(60)  not null,
    idem_key        uuid         not null,
    principal_id    uuid         not null,
    fingerprint     char(64)     not null,
    response_status smallint     not null,
    response_body   jsonb,
    resource_type   varchar(40),
    resource_id     uuid,
    created_at      timestamptz  not null default now(),
    expires_at      timestamptz  not null,
    unique (operation, idem_key)
);

create index if not exists idx_idempotency_key_expires_at
    on platform.idempotency_key (expires_at);

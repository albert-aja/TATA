-- Per (scope, document type, year) running counter used by NumberingService (ADR-007: Postgres, no Redis).
create schema if not exists platform;

create table platform.document_counter (
    scope_id   uuid        not null,
    doc_type   varchar(20) not null,
    year       int         not null,
    last_value bigint      not null,
    primary key (scope_id, doc_type, year)
);

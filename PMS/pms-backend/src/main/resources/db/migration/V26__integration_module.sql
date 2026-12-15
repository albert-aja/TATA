-- Phase 6a: Partner integration reconciliation table and org-wide INTEG_* permissions.

create table integ.shipment_reconciliation (
    id                  uuid primary key default gen_random_uuid(),
    shipment_id         uuid not null unique,
    shipment_no         varchar(60),
    partner_id          uuid references integ.integration_partner(id),
    partner_code        varchar(40),
    external_receipt_id uuid,
    external_receipt_no varchar(80),
    status              varchar(25) not null default 'AWAITING_RECEIPT'
                        check (status in ('AWAITING_RECEIPT', 'MATCHED', 'VARIANCE_OPEN', 'ENTITY_MISMATCH', 'RESOLVED')),
    variance_summary    jsonb not null default '[]'::jsonb,
    resolution_note     varchar(500),
    resolved_by         uuid,
    resolved_at         timestamptz,
    last_event_id       uuid,
    created_at          timestamptz not null default now(),
    updated_at          timestamptz not null default now()
);
create index ix_integ_ship_recon_status on integ.shipment_reconciliation (status, updated_at desc);

insert into iam.permission(code, description) values
    ('INTEG_VIEW',   'View integration partners, outbox/inbox events, delivery logs, and shipment reconciliations (org-wide)'),
    ('INTEG_MANAGE', 'Manage integration partners, replay dead-letter outbox events, and resolve reconciliations (org-wide)');

insert into iam.role_permission(role_id, permission_code)
    select r.id, p.code
      from iam.role r
     cross join (values ('INTEG_VIEW'), ('INTEG_MANAGE')) as p(code)
     where r.code = 'SUPER_ADMIN';

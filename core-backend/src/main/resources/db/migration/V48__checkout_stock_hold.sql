-- Online orders have no salesperson; unpaid ones hold stock only until payment_expires_at.
alter table sales_order alter column salesperson_employee_id drop not null;
alter table sales_order add column payment_expires_at timestamptz;
create index idx_sales_order_payment_expiry on sales_order (payment_expires_at)
    where payment_expires_at is not null;

-- These tables predate BaseEntity's audit columns; checkout and hold expiry cannot read or write them without these.
alter table fulfillment_group
    add column if not exists created_at timestamptz not null default now(),
    add column if not exists updated_at timestamptz not null default now(),
    add column if not exists created_by uuid,
    add column if not exists updated_by uuid;
alter table fulfillment_group_item
    add column if not exists created_at timestamptz not null default now(),
    add column if not exists updated_at timestamptz not null default now(),
    add column if not exists created_by uuid,
    add column if not exists updated_by uuid;
alter table customer_payment
    add column if not exists created_at timestamptz not null default now(),
    add column if not exists updated_at timestamptz not null default now(),
    add column if not exists created_by uuid,
    add column if not exists updated_by uuid;
-- Paying an order looks the customer up to notify them; a failed query there aborts the whole payment.
alter table storefront_customer
    add column if not exists created_at timestamptz not null default now(),
    add column if not exists updated_at timestamptz not null default now(),
    add column if not exists created_by uuid,
    add column if not exists updated_by uuid;

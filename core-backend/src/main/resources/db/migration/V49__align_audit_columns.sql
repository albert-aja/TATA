-- These tables predate BaseEntity's audit columns, so Hibernate could not read them. Columns that already exist are skipped.
alter table budget_request
    add column if not exists created_at timestamptz not null default now(),
    add column if not exists updated_at timestamptz not null default now(),
    add column if not exists created_by uuid,
    add column if not exists updated_by uuid;
alter table collection_attempt
    add column if not exists created_at timestamptz not null default now(),
    add column if not exists updated_at timestamptz not null default now(),
    add column if not exists created_by uuid,
    add column if not exists updated_by uuid;
alter table commission_tier
    add column if not exists created_at timestamptz not null default now(),
    add column if not exists updated_at timestamptz not null default now(),
    add column if not exists created_by uuid,
    add column if not exists updated_by uuid;
alter table customer_cart
    add column if not exists created_at timestamptz not null default now(),
    add column if not exists updated_at timestamptz not null default now(),
    add column if not exists created_by uuid,
    add column if not exists updated_by uuid;
alter table customer_cart_item
    add column if not exists created_at timestamptz not null default now(),
    add column if not exists updated_at timestamptz not null default now(),
    add column if not exists created_by uuid,
    add column if not exists updated_by uuid;
alter table customer_wishlist_item
    add column if not exists created_at timestamptz not null default now(),
    add column if not exists updated_at timestamptz not null default now(),
    add column if not exists created_by uuid,
    add column if not exists updated_by uuid;
alter table employee_attendance
    add column if not exists created_at timestamptz not null default now(),
    add column if not exists updated_at timestamptz not null default now(),
    add column if not exists created_by uuid,
    add column if not exists updated_by uuid;
alter table expense
    add column if not exists created_at timestamptz not null default now(),
    add column if not exists updated_at timestamptz not null default now(),
    add column if not exists created_by uuid,
    add column if not exists updated_by uuid;
alter table expense_category
    add column if not exists created_at timestamptz not null default now(),
    add column if not exists updated_at timestamptz not null default now(),
    add column if not exists created_by uuid,
    add column if not exists updated_by uuid;
alter table leave_request
    add column if not exists created_at timestamptz not null default now(),
    add column if not exists updated_at timestamptz not null default now(),
    add column if not exists created_by uuid,
    add column if not exists updated_by uuid;
alter table payment_allocation
    add column if not exists created_at timestamptz not null default now(),
    add column if not exists updated_at timestamptz not null default now(),
    add column if not exists created_by uuid,
    add column if not exists updated_by uuid;
alter table payment_custody
    add column if not exists created_at timestamptz not null default now(),
    add column if not exists updated_at timestamptz not null default now(),
    add column if not exists created_by uuid,
    add column if not exists updated_by uuid;
alter table payroll_period
    add column if not exists created_at timestamptz not null default now(),
    add column if not exists updated_at timestamptz not null default now(),
    add column if not exists created_by uuid,
    add column if not exists updated_by uuid;
alter table payroll_slip
    add column if not exists created_at timestamptz not null default now(),
    add column if not exists updated_at timestamptz not null default now(),
    add column if not exists created_by uuid,
    add column if not exists updated_by uuid;
alter table receivable
    add column if not exists created_at timestamptz not null default now(),
    add column if not exists updated_at timestamptz not null default now(),
    add column if not exists created_by uuid,
    add column if not exists updated_by uuid;
alter table receivable_installment
    add column if not exists created_at timestamptz not null default now(),
    add column if not exists updated_at timestamptz not null default now(),
    add column if not exists created_by uuid,
    add column if not exists updated_by uuid;
alter table repair_ticket
    add column if not exists created_at timestamptz not null default now(),
    add column if not exists updated_at timestamptz not null default now(),
    add column if not exists created_by uuid,
    add column if not exists updated_by uuid;
alter table stock_disposal
    add column if not exists created_at timestamptz not null default now(),
    add column if not exists updated_at timestamptz not null default now(),
    add column if not exists created_by uuid,
    add column if not exists updated_by uuid;
alter table stock_return
    add column if not exists created_at timestamptz not null default now(),
    add column if not exists updated_at timestamptz not null default now(),
    add column if not exists created_by uuid,
    add column if not exists updated_by uuid;
alter table stock_return_disposition
    add column if not exists created_at timestamptz not null default now(),
    add column if not exists updated_at timestamptz not null default now(),
    add column if not exists created_by uuid,
    add column if not exists updated_by uuid;
alter table storefront_address
    add column if not exists created_at timestamptz not null default now(),
    add column if not exists updated_at timestamptz not null default now(),
    add column if not exists created_by uuid,
    add column if not exists updated_by uuid;
alter table storefront_payment_method
    add column if not exists created_at timestamptz not null default now(),
    add column if not exists updated_at timestamptz not null default now(),
    add column if not exists created_by uuid,
    add column if not exists updated_by uuid;
alter table task_comment
    add column if not exists created_at timestamptz not null default now(),
    add column if not exists updated_at timestamptz not null default now(),
    add column if not exists created_by uuid,
    add column if not exists updated_by uuid;
alter table vehicle
    add column if not exists created_at timestamptz not null default now(),
    add column if not exists updated_at timestamptz not null default now(),
    add column if not exists created_by uuid,
    add column if not exists updated_by uuid;
alter table warranty_claim
    add column if not exists created_at timestamptz not null default now(),
    add column if not exists updated_at timestamptz not null default now(),
    add column if not exists created_by uuid,
    add column if not exists updated_by uuid;
alter table wishlist_price_drop_alert_log
    add column if not exists created_at timestamptz not null default now(),
    add column if not exists updated_at timestamptz not null default now(),
    add column if not exists created_by uuid,
    add column if not exists updated_by uuid;

-- These declared the auditor columns as text, but the auditor is an employee UUID. A non-UUID value aborts the migration.
alter table customer_eta_notification
    alter column created_by type uuid using nullif(created_by, '')::uuid,
    alter column updated_by type uuid using nullif(updated_by, '')::uuid;
alter table fleet_geofence_zone
    alter column created_by type uuid using nullif(created_by, '')::uuid,
    alter column updated_by type uuid using nullif(updated_by, '')::uuid;
alter table geofence_breach_event
    alter column created_by type uuid using nullif(created_by, '')::uuid,
    alter column updated_by type uuid using nullif(updated_by, '')::uuid;
alter table operational_task
    alter column created_by type uuid using nullif(created_by, '')::uuid,
    alter column updated_by type uuid using nullif(updated_by, '')::uuid;
alter table product_review
    alter column created_by type uuid using nullif(created_by, '')::uuid,
    alter column updated_by type uuid using nullif(updated_by, '')::uuid;
alter table scheduled_report_config
    alter column created_by type uuid using nullif(created_by, '')::uuid,
    alter column updated_by type uuid using nullif(updated_by, '')::uuid;
alter table scheduled_report_log
    alter column created_by type uuid using nullif(created_by, '')::uuid,
    alter column updated_by type uuid using nullif(updated_by, '')::uuid;
alter table telematics_telemetry_log
    alter column created_by type uuid using nullif(created_by, '')::uuid,
    alter column updated_by type uuid using nullif(updated_by, '')::uuid;
alter table vehicle_fuel_log
    alter column created_by type uuid using nullif(created_by, '')::uuid,
    alter column updated_by type uuid using nullif(updated_by, '')::uuid;
alter table vehicle_incident_report
    alter column created_by type uuid using nullif(created_by, '')::uuid,
    alter column updated_by type uuid using nullif(updated_by, '')::uuid;
alter table vehicle_maintenance_schedule
    alter column created_by type uuid using nullif(created_by, '')::uuid,
    alter column updated_by type uuid using nullif(updated_by, '')::uuid;
alter table vehicle_telematics_device
    alter column created_by type uuid using nullif(created_by, '')::uuid,
    alter column updated_by type uuid using nullif(updated_by, '')::uuid;

-- A8 RLS Spike: Standalone PostgreSQL verification script (doc 11 §4.2)
-- Run as migration/superuser against a disposable Postgres instance after Flyway V1..V30.
-- Demonstrates:
--   1. Non-owner application role (pms_app) without SUPERUSER / BYPASSRLS
--   2. FORCE ROW LEVEL SECURITY on scoped tables (inv.*, wo.*, cost.*)
--   3. Fail-closed policy when pms.factory_ids is unset or empty
--   4. Transaction-local set_config('pms.factory_ids', ..., true) (no pool leakage)
--   5. WITH CHECK guards against cross-factory inserts and updates

DO $$
BEGIN
    IF NOT EXISTS (SELECT 1 FROM pg_roles WHERE rolname = 'pms_app') THEN
        CREATE ROLE pms_app LOGIN PASSWORD 'pms_app_spike' NOSUPERUSER NOCREATEDB NOCREATEROLE NOBYPASSRLS;
    END IF;
END $$;

GRANT USAGE ON SCHEMA org, iam, item, inv, wo, qc, cost, approval, notif, platform TO pms_app;
GRANT SELECT, INSERT, UPDATE, DELETE ON ALL TABLES IN SCHEMA inv, wo, cost TO pms_app;
GRANT SELECT ON ALL TABLES IN SCHEMA org, iam, item TO pms_app;

-- Helper function: parses comma-separated UUIDs from transaction-local setting; empty/unset -> empty array (fail-closed)
CREATE OR REPLACE FUNCTION platform.current_factory_scope()
RETURNS uuid[]
LANGUAGE sql
STABLE
AS $$
    SELECT CASE
        WHEN coalesce(nullif(current_setting('pms.factory_ids', true), ''), '') = '' THEN ARRAY[]::uuid[]
        ELSE string_to_array(current_setting('pms.factory_ids', true), ',')::uuid[]
    END;
$$;

-- Enable & force RLS on representative scoped tables
ALTER TABLE inv.stock_balance ENABLE ROW LEVEL SECURITY;
ALTER TABLE inv.stock_balance FORCE ROW LEVEL SECURITY;

ALTER TABLE inv.stock_ledger ENABLE ROW LEVEL SECURITY;
ALTER TABLE inv.stock_ledger FORCE ROW LEVEL SECURITY;

ALTER TABLE wo.work_order ENABLE ROW LEVEL SECURITY;
ALTER TABLE wo.work_order FORCE ROW LEVEL SECURITY;

ALTER TABLE cost.production_cost ENABLE ROW LEVEL SECURITY;
ALTER TABLE cost.production_cost FORCE ROW LEVEL SECURITY;

-- Policies: SELECT / INSERT / UPDATE / DELETE
DROP POLICY IF EXISTS pms_scope_stock_balance ON inv.stock_balance;
CREATE POLICY pms_scope_stock_balance ON inv.stock_balance
    USING (factory_id = ANY(platform.current_factory_scope()))
    WITH CHECK (factory_id = ANY(platform.current_factory_scope()));

DROP POLICY IF EXISTS pms_scope_stock_ledger_select ON inv.stock_ledger;
CREATE POLICY pms_scope_stock_ledger_select ON inv.stock_ledger
    FOR SELECT
    USING (factory_id = ANY(platform.current_factory_scope()));

DROP POLICY IF EXISTS pms_scope_stock_ledger_insert ON inv.stock_ledger;
CREATE POLICY pms_scope_stock_ledger_insert ON inv.stock_ledger
    FOR INSERT
    WITH CHECK (factory_id = ANY(platform.current_factory_scope()));

DROP POLICY IF EXISTS pms_scope_work_order ON wo.work_order;
CREATE POLICY pms_scope_work_order ON wo.work_order
    USING (factory_id = ANY(platform.current_factory_scope()))
    WITH CHECK (factory_id = ANY(platform.current_factory_scope()));

DROP POLICY IF EXISTS pms_scope_production_cost ON cost.production_cost;
CREATE POLICY pms_scope_production_cost ON cost.production_cost
    USING (factory_id = ANY(platform.current_factory_scope()))
    WITH CHECK (factory_id = ANY(platform.current_factory_scope()));

-- Example EXPLAIN verification (run inside transaction as pms_app):
-- BEGIN;
-- SELECT set_config('pms.factory_ids', '00000000-0000-0000-0000-000000000001', true);
-- EXPLAIN (ANALYZE, BUFFERS) SELECT * FROM inv.stock_balance WHERE factory_id = '00000000-0000-0000-0000-000000000001';
-- COMMIT;

# contracts

The **only artifact shared between SMS and PMS**: specifications, not code.

- OpenAPI files for the optional integration APIs
- JSON Schemas for integration events (envelope + shipment events + manufacturing cost events: standard revision, production finalized, correction — see ADR-018)

Rules: versioned files only; breaking change = new major version side by side; neither system imports the other's code or reads its database. See `../docs/architecture/03-integration-contracts.md` (catalogue) and `../docs/architecture/08-platform-standards.md` §3 (envelope rules).

## Status (2026-12-15)

| Item | Status |
|---|---|
| `events/envelope.schema.json` (common event envelope v1, wire-aligned with PMS/SMS HTTP senders) | **Finalized (v1)** |
| Shipment event schemas (`pms.shipment.dispatched`, `pms.shipment.cancelled`, `sms.goods.received`, `sms.goods.rejected`) | **Finalized (v1)** under `events/*.v1.schema.json` |
| Cost event schemas (`pms.cost.standard_revision.published`, `pms.cost.production_finalized`, `pms.cost.correction_published`) | **Finalized (v1)** under `events/pms.cost.*.v1.schema.json` |
| `openapi/integration-v1.yaml` (HMAC partner endpoints) | **Finalized (v1)** |
| Two-sided schema & wire validation | Covered by PMS `ContractSchemasUnitTest` & SMS `ContractSchemasAndWireCompatibilityTest` (8 schema files) |

Event naming: `<producer>.<aggregate>.<past-tense-verb>`, lowercase, for example `pms.shipment.dispatched`.

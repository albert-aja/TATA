# contracts

The **only artifact shared between SMS and PMS**: specifications, not code.

- OpenAPI files for the optional integration APIs
- JSON Schemas for integration events (envelope + shipment events + manufacturing cost events: standard revision, production finalized, correction — see ADR-018)

Rules: versioned files only; breaking change = new major version side by side; neither system imports the other's code or reads its database. See `../docs/architecture/03-integration-contracts.md` (catalogue) and `../docs/architecture/08-platform-standards.md` §3 (envelope rules).

## Status (2026-12-12)

| Item | Status |
|---|---|
| `events/envelope.schema.json` (common event envelope v1) | **Designed** — awaiting approval |
| Shipment event schemas (`pms.shipment.dispatched` etc.) | Re-scoped to Phase 5, written with the shipment design (schemas drafted before the document exists would be guesses) |
| OpenAPI for integration APIs | Phase 6 |
| CI validation of schema files | Roadmap item A6 (no CI exists yet) |

Event naming: `<producer>.<aggregate>.<past-tense-verb>`, lowercase, for example `pms.shipment.dispatched`.

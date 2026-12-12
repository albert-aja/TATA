# contracts

The **only artifact shared between SMS and PMS**: specifications, not code.

- OpenAPI files for the optional integration APIs
- JSON Schemas for integration events (envelope + shipment events + manufacturing cost events: standard revision, production finalized, correction — see ADR-018)

Rules: versioned files only; breaking change = new major version side by side; neither system imports the other's code or reads its database. Contents are drafted in roadmap Phase 0 and implemented in Phase 6. See `../docs/architecture/03-integration-contracts.md`.

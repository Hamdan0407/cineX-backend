# Local Catalog data migration

Use `scripts/migrate-catalog-local.ps1` only with native local PostgreSQL. The script is intentionally restricted to `cinex_phase2_test` and `cinex_catalog_phase3`. It exports a repeatable-read, read-only snapshot, then imports all four tables in one transaction and validates row counts plus ordered JSON MD5 checksums. CSV snapshots and manifests remain ignored under `.tools/catalog-migration/`.

The target runtime role has SELECT only; the separate owner role applies migrations/imports. Import preserves IDs and all selected columns, with foreign keys validating relationships. Rerunning is restartable through a full transactional read-model replacement. Import commits a migration generation which discovery cache keys use; failed imports roll back without advancing the generation. There are no source timestamp columns on the four legacy entities, so no historical timestamps can be reconstructed. Provider metadata and search outbox are separate target tables, not fabricated from test rows.

An interruption during import rolls back that target transaction; an interruption during export leaves the old target unchanged. The script does not yet maintain a durable cross-database promotion state or automatically roll back a committed import when post-commit checksum verification fails. Those failure-injection checks remain a Phase 3 gate.

Local trust-authenticated roles are not proof of production password isolation. Configure separate credentials, verified host authentication and least-privilege production database/network policies before any deployment. Never aim this script at production.

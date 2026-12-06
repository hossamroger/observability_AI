# Unified Observability Platform

Unified observability dashboard for Google Analytics 4, Dynatrace, and ELK, with Oracle 19c storage and Slack alerts.

## Target architecture
- Backend: Java 8, Spring Boot 2.7.18, WAR deployment on Oracle WebLogic 12c (exact version compatibility to be verified)
- Local development: executable WAR with embedded Tomcat
- Frontend: Angular
- Database: Oracle 19c, separate observability schema
- Sources: GA4 (Web, Android, iOS), Dynatrace, ELK
- Design: modular connectors, descriptive structured logs, configurable SLOs and alert rules

## Status
Starter source files are present in this repository. No deployment or integration tests have been run. Do not treat this README as a completed application.

## Security
Never commit API tokens, credentials, or production secrets. Use environment-specific secret management.

## Shared service catalog
- Local: existing file-backed H2 initializes `OBS_SERVICE_CATALOG` automatically. Restart backend and frontend; in Services > Load discovery > Service catalog, use **Migrate saved browser catalog** if revision is zero, or import the verified CSV. Migration is explicit; it never overwrites an existing shared catalog. The old browser copy is retained for recovery but is no longer used for analytics.
- The catalog is a single bounded JSON/CLOB snapshot (up to 5,000 validated mappings) with an optimistic revision. An approved import atomically replaces the whole catalog; failed/conflicting imports do not change it. Successful previous revisions are not archived by this feature; keep source CSVs and normal database backups.
- All users on the same backend/database load the central catalog when opening Services, or via Reload catalog. No periodic catalog query or BigQuery call.
- Oracle 19c: apply `database/oracle19c/003_service_catalog.sql` once as the observability schema owner before using this feature. Use normal DB backup/change management. No service metadata is included in this migration.
- Local writes are enabled only in the local profile and for a loopback peer. Do not expose a local development proxy/server to untrusted networks: a proxy can make remote requests appear local. Use the WebLogic profile for deployed environments. Production catalog writes default to disabled. Before enabling `OBS_CATALOG_ADMIN_WRITE_ENABLED=true`, configure and verify container authentication and the `OBS_CATALOG_ADMIN` role mapping. The API requires both an authenticated principal and the role. Catalog reads follow the existing dashboard access boundary; protect the entire dashboard behind the organization's authenticated access layer, and set appropriate HTTP request limits. This feature does not implement authentication for the overall dashboard.
- Catalog replacement uses JSON PUT and a revision precondition. Do not enable permissive cross-origin access. If a save times out, reload to check the committed revision before retrying.

# Cloud deployment preparation (not yet production-ready)

This repository contains Angular 18.2 (`frontend/`), Spring Boot 3.5.16 (`backend/`), PostgreSQL, separate master/tenant databases, and Flyway migrations. The POM preserves Java 17 as the local default, while the Docker build explicitly compiles and runs with Java 25. The Java 25 JAR and selected APIs were tested locally against the Neon test branch; Docker and production workload tests remain outstanding. There is no Maven wrapper in the repository, so the candidate Docker build uses the official Maven image with Java 25.

## Stop conditions before creating a live service

1. Build and run the actual Docker image on Java 25 and measure total container memory (not just heap) under realistic requests and the 512 MB limit. A local Windows JAR smoke test with `-Xmx256m` is not a container or load test.
2. Resolve tenant routing: Cloudflare's single `pages.dev` host does not supply `{tenant}`. The current frontend can select one configured `TENANT_CODE` per build; the platform login and multiple tenants require an explicit, secure routing design. Existing generated tenant login links default to localhost. Setting `TENANT_LOGIN_URL_TEMPLATE` to one Pages URL does not by itself pass a tenant code.
3. Resolve tenant provisioning on Neon: `TenantDatabaseProvisioner` derives new tenant JDBC URLs from the master URL and drops its query parameters; created tenant connections therefore do not explicitly carry `sslmode`, and privilege/connection behavior has not been validated against Neon. Master table tenant records also hold database connection details. Do not point restored local tenant URLs at production or enable tenant creation/deletion until this is addressed and tested.
4. Render free blocks SMTP ports 25/465/587. Existing email verification, password reset, invitation and notices use SMTP. Choose and approve an HTTPS email delivery integration, or use an environment where those features actually work. No email provider is added here.
5. Tenant logos saved by `TenantLogoStorageService` under `uploads/tenant-logos` are ephemeral on Render Free. Existing product photos are stored as JSON data in the tenant database; platform media and user profile images are stored in PostgreSQL. Purchase-order PDFs are generated on request and sales invoices are browser-printed. Review their size/performance against Neon quotas. Proposed persistent replacement for filesystem logos: Cloudflare R2, subject to free-tier limits and explicit approval; no dependency or bucket is introduced here.
6. Back up and rehearse restoration. Do not migrate real customer data or change live tenant metadata without explicit approval. Existing local profile/user changes are uncommitted and the POS commit may not yet be pushed; remote deployments only contain committed and pushed files.
7. The repository currently tracks Angular cache files despite the ignore rule. Review their contents and remove tracked artifacts in a separately reviewed cleanup; adding an ignore rule alone does not untrack them. A limited pattern scan is not a complete secret audit.

## 1. Neon Free

Create a Neon account and free project in a suitable region. Record quota/usage alerts. Use the direct (non-pooler) endpoint for migrations and backup. Provision a master database and one separate database for each tenant using Neon Console or a suitably authorized role. Configure a role with only required privileges; test `CREATE DATABASE` and database-per-tenant operations separately before enabling provisioning. In JDBC format use:

`jdbc:postgresql://NEON_DIRECT_HOST:5432/MASTER_DB?sslmode=verify-full`

Put the username and password in Render secrets, not in the URL, frontend, logs or repository. `sslmode=require` also requires encryption; `verify-full` additionally validates identity. The cloud profile validates the **master** URL, but tenant URLs must independently be checked. Neon rejects non-TLS connections. Test the certificate trust path using the actual JVM image. A master pool of at most 3 and each tenant pool of at most 3 are initial limits, not a global cap: five active tenant pools can consume up to 18 connections including master. Validate workload and quota before production.

## 2. Migrations and existing data

The app intentionally does **not** automatically run existing master or tenant migrations: `DataInitializer` only logs, and Spring's single-datasource Flyway runner is off. Master and tenant migration locations have independent histories. `hibernate.hbm2ddl.auto` is set to `none` for both entity managers in cloud. A health response does not prove schema readiness.

For a fresh demo, run the approved master Flyway migrations from `backend/src/main/resources/db/migration/master` against an empty master database and tenant migrations from `backend/src/main/resources/db/migration/tenant` against each separate empty tenant database, using direct connections and a pinned compatible Flyway release. Use `info` and `validate`, then `migrate` only against the intended disposable database. Do not run both locations against one database. There is no generic migration CLI wired into this repository; the Java runners are explicitly invoked by code, not by startup. Establish and test an operator-controlled migration job before deployment. Neither a platform admin nor tenant admin should be created with a default password; prepare a secure provisioning procedure.

For existing data, first follow `backend/docs/database-inventory-and-baseline.md`, take verified backups of **master and each tenant database**, and rehearse on separate disposable databases. In a secure shell, with `PGHOST`, `PGPORT`, `PGUSER`, `PGDATABASE`, `PGSSLMODE` and credentials supplied by a secure `.pgpass`/environment (never pasted into a command or committed):

```sh
pg_dump --format=custom --no-owner --no-acl --file=master.dump
pg_restore --list master.dump
# After explicitly selecting a NEW EMPTY disposable target database:
pg_restore --exit-on-error --no-owner --no-acl --dbname="$TARGET_DATABASE" master.dump
```

Repeat for every tenant; use filenames outside the repository and encrypted storage. Use a `pg_dump` major version at least as new as the source PostgreSQL version, and verify that the target PostgreSQL major/version supports the dump and extensions. PostgreSQL restore is not guaranteed to work from a newer major to an older one. Check row counts, indexes, constraints and `flyway_schema_history` on the restored copy. A restore includes migration history: do not baseline, replay V1 or disable validation to hide differences. Rewrite **only approved staging metadata** to staging tenant database URLs/credentials, preserving existing production data and history. Test login, products, purchases, stock and invoices before requesting approval for any real migration. Never use `--clean`, drop or reset existing databases as part of these steps.

## 3. Render backend (after blockers and explicit deployment approval)

Authorize Render to read this private GitHub repository. Create a Blueprint from `render.yaml` or configure a Docker Web Service manually: branch `main`, root directory `backend`, Dockerfile `./Dockerfile`, Free plan, port from `PORT`, health path `/healthz`. Blueprint build filters are repository-root relative (`backend/**`, `render.yaml`). `autoDeployTrigger` is initially `off`; after explicit approval, set it to `checksPass` only after required CI checks are working. A Blueprint/service creation itself can deploy; do not create it until approved. Render's Docker context is `backend`, and `.dockerignore` excludes `.env`, uploads and build artifacts.

Set in Render's environment UI (never in Git):

| Key | Setting |
| --- | --- |
| `SPRING_PROFILES_ACTIVE` | `cloud` |
| `SPRING_APPLICATION_NAME` | `stack-portal-backend` |
| `SPRING_DATASOURCE_URL`, `SPRING_DATASOURCE_USERNAME`, `SPRING_DATASOURCE_PASSWORD` | Neon master JDBC URL with TLS and separate credentials |
| `JWT_SECRET` | Fresh strong random secret, encoded in the form expected by the existing JWT service |
| `JWT_ACCESS_TOKEN_EXPIRATION_MINUTES`, `JWT_REFRESH_TOKEN_EXPIRATION_DAYS` | Explicit chosen values, e.g. `15`, `7` |
| `CORS_ALLOWED_ORIGINS` | Exact HTTPS Pages origin(s), comma separated; no wildcard, path or trailing slash |
| `CORS_ALLOWED_METHODS`, `CORS_ALLOWED_HEADERS`, `CORS_ALLOW_CREDENTIALS` | `GET,POST,PUT,PATCH,DELETE,OPTIONS`; `Authorization,Content-Type,X-Tenant-ID,X-Tenant-Code`; `false` for the existing bearer-token flow |
| `FRONTEND_URL`, `BACKEND_URL` | Exact HTTPS Pages origin and Render origin |
| `TENANT_LOGIN_URL_TEMPLATE` | Explicit HTTPS login template after tenant routing is solved |
| `MAIL_HOST`, `MAIL_PORT`, `MAIL_USERNAME`, `MAIL_PASSWORD`, `MAIL_SMTP_AUTH`, `MAIL_SMTP_STARTTLS_ENABLE` | Existing required SMTP configuration; **does not solve the free SMTP port restriction** |
| `GOOGLE_CLIENT_ID`, `GOOGLE_CLIENT_SECRET` | Configured values when Google sign-in is enabled; placeholders do not enable it |
| `JAVA_TOOL_OPTIONS` | `-Xmx256m`, initial setting only |

Render injects `PORT`. `DB_MAXIMUM_POOL_SIZE`, `DB_MINIMUM_IDLE`, `TENANT_DB_MAXIMUM_POOL_SIZE`, `TENANT_DB_MINIMUM_IDLE` default to 3/0 per pool in the cloud profile. Local `.env` settings remain separate. Do not use `DATABASE_MIGRATION_BASELINE_ON_MIGRATE=true` as a shortcut.

## 4. Cloudflare Pages frontend (after explicit approval)

Authorize Cloudflare Pages to read the same private repo. Select production branch `main`; root directory `frontend`; Node `22` (`.nvmrc`); build command `npm ci && npm run build`; output directory `dist/stack-portal-frontend`. In Pages build variables set:

```text
CLOUD_BUILD=true
API_BASE_URL=https://YOUR_RENDER_SERVICE.onrender.com/api
GOOGLE_CLIENT_ID=
GOOGLE_IDENTITY_SERVICES_URL=https://accounts.google.com/gsi/client
APP_NAME=Stack Portal
ENVIRONMENT_NAME=cloud
ENABLE_GOOGLE_SIGN_IN=false
TENANT_CODE=YOUR_DEMO_TENANT_CODE
```

`TENANT_CODE` is optional and public, and pins that build to one tenant; leave unset for platform login, pending the routing solution. Only these allowlisted public values are emitted to `assets/env.js`; never add backend credentials. Cloud builds read dashboard variables only, not a local `.env`. Cloudflare Pages provides SPA fallback when there is no root `404.html`; no catch-all `_redirects` is used because it could intercept asset requests. In Pages build watch paths include `frontend/**`; verify settings relative to repository root in the dashboard. Set the exact Pages origin in Render CORS and redeploy backend after the origin is known. Restrict preview deployments or separately authorize their exact origins; do not wildcard them.

Cloudflare's Git integration builds automatically after its setup. Do not connect or enable automatic deployments before explicit approval and passing checks. After approval, configure branch protection / CI checks and verify provider behavior for frontend and backend separately; provider Git integrations do not automatically guarantee both sides deploy atomically. A failed or slow backend request is surfaced to the user; non-idempotent operations are not automatically retried.

## 5. Verification, limits and rollback

- Confirm `GET /healthz` returns 200 without credentials; it is liveness only. Unauthenticated protected API requests must fail, and CORS preflight must allow only the configured origin. Check the direct Angular route refresh and asset loading on Pages.
- In an isolated demo tenant, test sign-in, refresh/session expiry and authorization, product CRUD, purchase order receiving and stock, cash sale idempotency, invoice/print and customer history. Use non-sensitive test data. Test cold start behavior and do not repeat a sale blindly on timeout; use its request key and check the order list.
- Render Free may sleep after inactivity and has limited workspace hours and ephemeral files. Neon Free has storage/compute limits; monitor actual usage and maintain independent backups. A 256 MB heap is not a 256 MB total process; verify actual peak container memory stays below 512 MB under concurrency. No real sales production readiness is asserted by this document.
- Back up master and every tenant on a schedule, securely copy and verify archives, and rehearse `pg_restore` on an empty isolated database. Follow provider-specific recovery procedures; do not restore over an existing database without an approved plan.
- Roll back application deployments to the last verified provider release while preserving database compatibility. Do not roll back/drop Flyway migrations automatically. If a forward schema fix is necessary, test it on a restored copy first.
- Troubleshooting: 500 may indicate an unapplied tenant migration or stale backend; inspect sanitized server logs and Flyway `info`. 403 CORS requires the exact frontend origin. Login failures can indicate tenant routing or wrong credentials; do not paste secrets into logs. Missing logos indicate ephemeral filesystem. Cold-start delays and exhausted free quotas can appear as temporary failures.

References: [Render free limits](https://render.com/docs/free), [Render Blueprint](https://render.com/docs/blueprint-spec), [Cloudflare Pages monorepos](https://developers.cloudflare.com/pages/configuration/monorepos/), [Neon TLS](https://neon.com/docs/connect/connect-securely), [Neon connection pooling](https://neon.com/docs/connect/connection-pooling), [Spring Boot 3.5 requirements](https://docs.spring.io/spring-boot/3.5/system-requirements.html).

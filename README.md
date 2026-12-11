# Retail-Order-and-Payment-Transaction-Processing-Platform

The platform includes four Spring Boot services and a React frontend.
Pull requests and pushes to `main` run the [CI pipeline](.github/workflows/README.md)
for backend tests, frontend checks, and Docker image builds.

## Local Docker Compose

Use Docker Engine with the Docker Compose plugin and Linux containers.
From the repository root, run:

```powershell
docker compose up --build
```

Open [the local frontend](http://127.0.0.1:8080) after it becomes healthy.
Compose starts PostgreSQL, Redis, and Kafka, applies Flyway migrations,
provisions the application database roles, and waits for the backend health
checks before starting the frontend. Nginx serves the app and forwards
`/api` to Order and `/payment-api` to Payment. Only the frontend is published
on the host, bound to loopback.

The default setup seeds customer `7f903c1d-b3d7-4c87-9427-89f65331d21e` and
SKU `DEMO-SKU` in warehouse `DEFAULT`. Use them to create an order or run the
checkout smoke test from a second terminal:

```powershell
docker compose ps -a
.\tests\integration\compose\smoke.ps1
```

The smoke test submits a demo order, waits for inventory reservation and
payment initiation, simulates payment success, and verifies the confirmed order
in history. It uses one demo stock unit per run. The migration and bootstrap
containers should show exit code 0.

The local defaults require no `.env` file. To override the port, database
passwords, or demo seed, copy `.env.example` to `.env` and set the
`RETAIL_*` values. Use `smoke.ps1 -BaseUrl http://127.0.0.1:<port>` if you change
the frontend port. The default database passwords are for local development.

See [failure recovery](docs/recovery.md) for readiness probes, outbox retry
behavior, dead-letter replay, and restart checks.

`docker compose down` stops the stack and keeps PostgreSQL and Kafka data.
For an isolated clean run without touching existing volumes, use a new project
name, for example `docker compose -p retail-clean up --build`. If the main stack
is already running, set a different `RETAIL_HTTP_PORT` for the clean run.

## Build without Docker

See [backend setup and conventions](backend/README.md) for prerequisites, module
details, and configuration placeholders.

Build the backend from the repository root in PowerShell:

```powershell
.\backend\mvnw.cmd -f backend/pom.xml clean verify
```

On Linux/macOS: `sh ./backend/mvnw -f backend/pom.xml clean verify`.

PostgreSQL structures, constraints, service ownership, and standalone Flyway
migrations are documented in [database design](docs/database-design.md) and the
[migration runbook](database/README.md). Migrations are run explicitly against a
configured database; backend builds do not apply them.

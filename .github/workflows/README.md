# CI pipeline

The workflows run for every pull request and every push to `main`.

| Workflow | Checks | Result on failure |
| --- | --- | --- |
| [Backend](backend.yml) | JDK 21, Maven wrapper `clean verify` for all backend modules | Failed job; JUnit suite summary and downloadable Surefire reports |
| [Frontend](frontend.yml) | Node 24, pinned pnpm, frozen install, TypeScript check and Vite build | Failed job with install, type, or build output |
| [Containers](containers.yml) | Compose syntax and separate builds of all four service images, migration image, and frontend image | Failed matrix job identifies the image |

The container workflow only builds images. It does not push images or deploy.
All jobs use the repository checkout and public package registries. No
application database, Kafka, Redis, registry credentials, or GitHub secrets
are needed for these checks. Workflows have read-only repository permissions.

The regular Maven run executes tests that do not need external services.
Integration suites guarded by `ORDER_DB_ROLLBACK_TEST`,
`PAYMENT_DB_CONCURRENCY_TEST`, `INVENTORY_DB_TEST`, `NOTIFICATION_DB_TEST`,
`CHECKOUT_E2E_TEST`, or `RETAIL_REDIS_TEST` require a disposable migrated
database and other services; they are not enabled in this CI pipeline. See
[backend setup](../../backend/README.md) and
[Kafka event design](../../docs/kafka-event-design.md) for those commands.

To reproduce locally, run `sh ./mvnw -B -ntp clean verify` in `backend/`,
`pnpm install --frozen-lockfile` followed by `pnpm build` in `frontend/`,
and the `docker build` commands from the container workflow at the repository
root. The Maven wrapper downloads its pinned distribution on first use.

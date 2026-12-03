# Notification Service

Maven module: `com.aniketh.retail:notification-service`.

Consumes the versioned retail Kafka topics. Order creation, payment success,
and payment failure generate a record in `notification_service.notifications`.
The record includes a customer ID, order ID, message, and `SIMULATED` status.
No email, SMS, or other outbound notification is sent.

Apply Flyway migration V10 and provision a login with membership in
`retail_notification_app`. Apply the [runtime database grants](../../../database/README.md).
Set `NOTIFICATION_DB_USER`, `NOTIFICATION_DB_PASSWORD`, and, if needed,
`NOTIFICATION_DB_URL` (default `jdbc:postgresql://localhost:5432/retail_platform`).
The service gets payment-event customer IDs from the Order Service HTTP API.
Set `ORDER_SERVICE_URL` if it runs somewhere other than `http://localhost:8081`.

From `backend/` in PowerShell:

```powershell
.\mvnw.cmd -pl services/notification-service -am clean verify
$env:RETAIL_EVENTS_ENABLED = "true"
$env:KAFKA_BOOTSTRAP_SERVERS = "localhost:9092"
java -jar services/notification-service/target/notification-service-0.1.0-SNAPSHOT.jar
```

The health endpoint listens on port `8084` by default. Set `SERVER_PORT` to
override it.

Kafka redelivery uses the existing retry and dead-letter configuration.
PostgreSQL deduplicates records by event ID and by notification type plus
source ID. Acknowledgment follows the committed insert, so a retry after an
insert cannot create another record. See the
[Kafka event contracts and setup](../../../docs/kafka-event-design.md).

Set `NOTIFICATION_DB_TEST=true` with a disposable migrated PostgreSQL database to
test persistence, retries, and duplicates with embedded Kafka.

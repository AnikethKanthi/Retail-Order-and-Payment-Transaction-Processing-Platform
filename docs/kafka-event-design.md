# Kafka Event Design

Enable the integration with `RETAIL_EVENTS_ENABLED=true` in the Order,
Payment, Inventory, and Notification services. Set `KAFKA_BOOTSTRAP_SERVERS`
to a reachable Kafka broker (default `localhost:9092`). Apply Flyway V8 and
the runtime grants before enabling producers. The services provision the
following topics and their matching `.dlt` topics through KafkaAdmin. Each
defaults to three partitions and one replica. Configure
`RETAIL_EVENTS_PARTITIONS` and `RETAIL_EVENTS_REPLICAS` consistently across
services if the broker requires different values.

| Topic | Producer | Kafka key | JSON payload |
| --- | --- | --- | --- |
| `order-created.v1` | Order | Order ID | `orderId`, `customerId`, `totalAmount`, `currency` |
| `payment-success.v1` | Payment | Order ID | `paymentId`, `orderId`, `amount`, `currency`, `success: true` |
| `payment-failed.v1` | Payment | Order ID | `paymentId`, `orderId`, `amount`, `currency`, `success: false` |
| `inventory-reserved.v1` | Inventory | Reservation ID | `reservationId`, `sku`, `warehouseCode`, `quantity` |
| `inventory-failed.v1` | Inventory | Reservation ID | `reservationId`, `sku`, `warehouseCode`, `quantity`, `reason` |

Each JSON message contains an `eventId` UUID, a numeric `version` of 1, an
ISO-8601 `occurredAt` timestamp, and a `payload` object. The Java records in
the shared module contain event contracts only. A breaking change requires
a new topic version and contract.

Business writes and their event outbox inserts commit together. Successful
idempotent retries enqueue no additional event. An inventory reservation
rejected for missing or insufficient stock emits an inventory-failed event
for that attempt and leaves the stock unchanged. A relay publishes committed
rows and removes them only after Kafka acknowledges the send. Failed sends
remain queued and are retried. A crash between acknowledgment and row
deletion can deliver the same `eventId` again. Consumers with side effects
should deduplicate by that ID. Consumers should not assume cross-topic
ordering.

Notification consumes all five topics in the `retail-notification-v1` group
and logs receipt. Checkout orchestration and notification delivery are separate
from this integration. Retryable consumer failures receive two retries with
500 ms between attempts. Invalid JSON, unknown versions, and inconsistent
topic/key combinations go directly to the matching dead-letter topic.
Failed dead-letter sends leave the source record eligible for redelivery.

`clean verify` tests the notification consumer using embedded Kafka.
With `INVENTORY_DB_TEST=true` and a disposable migrated PostgreSQL instance,
the inventory integration suite also tests outbox-to-Kafka delivery.

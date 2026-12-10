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
| `order-status-changed.v1` | Order | Order ID | `orderId`, `status` |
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

Notification consumes all six topics in the `retail-notification-v1` group.
Order creation and payment outcomes generate simulated customer notification
records after V10, with duplicate protection enforced in PostgreSQL. Payment
events resolve the customer through the Order Service, so they can be processed
before an order-created event arrives on the other topic. The Order Service
consumes order-created and payment outcome events in the `retail-checkout-v1`
group when managed checkout is enabled.
Retryable consumer failures use bounded exponential backoff, starting at
500 ms and doubling to a maximum of 5 seconds within a 15-second window.
Invalid JSON, unknown versions, and inconsistent
topic/key combinations go directly to the matching dead-letter topic.
Failed dead-letter sends leave the source record eligible for redelivery.
See [failure recovery](recovery.md) for replay steps and outbox retry behavior.

`clean verify` tests the notification consumer using embedded Kafka.
With `INVENTORY_DB_TEST=true` and a disposable migrated PostgreSQL instance,
the inventory integration suite also tests outbox-to-Kafka delivery.

## Managed checkout

Apply Flyway migration V9 and enable `RETAIL_CHECKOUT_ENABLED=true` in both
Order and Payment. Enable Kafka on Inventory with `RETAIL_EVENTS_ENABLED=true`
and point all services to the same broker. If setting `RETAIL_EVENTS_ENABLED`
explicitly on Order or Payment, set it to `true`. Set
`RETAIL_CHECKOUT_INVENTORY_URL`, `RETAIL_CHECKOUT_PAYMENT_URL`, and
`ORDER_SERVICE_URL` if using non-default service addresses. Provision stock in
the `DEFAULT` warehouse or configure `RETAIL_CHECKOUT_WAREHOUSE` on Order.
Keep the warehouse setting consistent while checkouts are pending.

Order creation returns `PENDING_PAYMENT`. The Order consumer reserves each
line using its immutable line ID, then initiates one mock payment using an
order-derived request key. Payment simulation is allowed after Order records
that payment ID. Use the Payment Service's existing simulation endpoint with
the payment ID listed under `GET /api/orders/{orderId}/payments`.

Payment success deducts reserved units and confirms the order. Payment failure
releases them and fails the order. Unavailable stock releases partial
reservations and fails the order before a payment starts. Zero-total orders
fail in managed checkout because the mock payment API requires a positive
amount. Order publishes final status events using its outbox. Manual order
status updates are disabled while managed checkout is enabled.

Order row locks and idempotent downstream calls make retries safe after a
partial failure. If retries are exhausted, inspect the dead-letter record,
resolve the underlying issue, and replay the original event to resume checkout.

For the end-to-end suite, package Payment and Inventory first. Point
`CHECKOUT_PAYMENT_JAR` and `CHECKOUT_INVENTORY_JAR` at their executable JARs,
set the three database connection configurations to the same disposable migrated
PostgreSQL database, and run Maven with `CHECKOUT_E2E_TEST=true`. The Order
test connection needs fixture-write access to the Order and Inventory schemas.
The test starts the other services and an embedded Kafka broker.

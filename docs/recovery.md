# Failure recovery

## Check readiness and dependencies

Run `docker compose ps -a` and inspect service logs with
`docker compose logs --tail=200 <service>`. Each backend exposes
`/actuator/health/liveness` and `/actuator/health/readiness`; Compose uses
readiness to decide when dependent services can start. Logs use ECS JSON and
Kafka consumer logs include `eventId` and `eventTopic` when an event was decoded.
Do not log or copy full customer or payment request bodies into incident notes.

## Temporary outages

An Order or Notification consumer retries failed processing with exponential
backoff (500 ms initially, doubling to at most 5 seconds, with a 15 second
retry window). Override `retail.events.retry.initial-ms`, `multiplier`,
`max-ms`, and `max-elapsed-ms` if needed. Validation failures go directly to
`<source-topic>.dlt`. Other failures go there when retries are exhausted.
If dead-letter publication fails, the consumer does not acknowledge the source
record. Keep source and dead-letter topics at the same partition count.

Outbox rows stay in PostgreSQL while Kafka is unavailable. The relay retries
after 5, 10, 20, 40, 80, 160, then at most 300 seconds. A service restart
does not remove these rows. Inspect them with a read-only query such as:

```sql
SELECT id, topic, message_key, attempt_count, next_attempt_at
FROM order_service.event_outbox ORDER BY next_attempt_at LIMIT 20;
```

Use the corresponding `payment_service` or `inventory_service` schema for
their outboxes. Fix connectivity first and let the relay drain the rows.
Avoid deleting or manually resending an outbox row: publishing can succeed
just before the database delete fails, which can produce a duplicate event.

## Dead-letter replay

1. Identify the source topic, partition, offset, event ID, and failure from the
   dead-letter record and service logs. Fix the cause before replay.
2. Read the exact dead-letter record, including its key and JSON value. Check
   that the envelope has the expected contract version and event ID. Replay
   only selected records; do not bulk replay an entire dead-letter topic.
3. Produce the original key and **unchanged JSON value** to the original
   source topic. Keep the original event ID. A new ID would defeat deduplication.
4. Confirm consumer progress, order/payment/inventory state, and that no new
   record appeared on the dead-letter topic. Record the replayed offset and ID.

For example, with Kafka CLI inside the `kafka` container, inspect one record
at offset `N` in partition `P` (replace the placeholders):

```text
kafka-console-consumer --bootstrap-server localhost:9092 --topic order-created.v1.dlt --partition P --offset N --max-messages 1 --property print.key=true --property key.separator='|'
```

After review, pass the exact `key|JSON` line to
`kafka-console-producer --bootstrap-server localhost:9092 --topic order-created.v1 --property parse.key=true --property key.separator='|'`.
Do not replay into a dead-letter topic. If the source value has no event ID or
cannot be decoded, quarantine it for investigation instead of editing it.

## Idempotency and restart checks

Order creation keys, payment request keys, inventory reservation IDs, and
notification event IDs are enforced in PostgreSQL. Redis is only a cache or
retry hint. Checkout uses order-line IDs for reservations and an order-scoped
payment key. Repeating a completed checkout event must not create another
payment or deduct stock twice. After a restart, check the persisted payment
and order status before sending a new request.

The opt-in `CheckoutEndToEndTest` starts the three checkout services with
embedded Kafka and a migrated disposable PostgreSQL database. It verifies
success, failure, duplicate messages and requests, and a payment-service
restart while checkout is pending. See `backend/services/order-service/README.md`
for its environment variables and run command. The normal Maven test suite
also covers transient and permanent Kafka failures with embedded Kafka.

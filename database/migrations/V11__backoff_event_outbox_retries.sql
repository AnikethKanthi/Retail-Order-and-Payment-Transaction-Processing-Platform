ALTER TABLE order_service.event_outbox ADD COLUMN attempt_count INTEGER NOT NULL DEFAULT 0;
ALTER TABLE payment_service.event_outbox ADD COLUMN attempt_count INTEGER NOT NULL DEFAULT 0;
ALTER TABLE inventory_service.event_outbox ADD COLUMN attempt_count INTEGER NOT NULL DEFAULT 0;

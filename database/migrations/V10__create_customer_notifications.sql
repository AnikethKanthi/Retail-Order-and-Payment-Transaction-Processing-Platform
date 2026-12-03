CREATE SCHEMA notification_service;

CREATE TABLE notification_service.notifications (
    event_id UUID PRIMARY KEY,
    customer_id UUID NOT NULL,
    order_id UUID NOT NULL,
    source_id UUID NOT NULL,
    kind VARCHAR(24) NOT NULL CHECK (kind IN ('ORDER_CREATED', 'PAYMENT_SUCCESS', 'PAYMENT_FAILED')),
    message TEXT NOT NULL CHECK (btrim(message) <> ''),
    delivery_status VARCHAR(16) NOT NULL DEFAULT 'SIMULATED' CHECK (delivery_status = 'SIMULATED'),
    created_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
    UNIQUE (kind, source_id)
);

CREATE INDEX notifications_customer_created_idx ON notification_service.notifications (customer_id, created_at DESC);

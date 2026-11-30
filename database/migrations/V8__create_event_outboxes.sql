DO $$
DECLARE
    schema_name text;
BEGIN
    FOREACH schema_name IN ARRAY ARRAY['order_service', 'payment_service', 'inventory_service']
    LOOP
        EXECUTE format('CREATE TABLE %I.event_outbox (
            id UUID PRIMARY KEY,
            topic TEXT NOT NULL,
            message_key TEXT NOT NULL,
            body TEXT NOT NULL,
            created_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
            next_attempt_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP
        )', schema_name);
        EXECUTE format('CREATE INDEX event_outbox_due_idx ON %I.event_outbox (next_attempt_at, created_at)', schema_name);
    END LOOP;
END
$$;

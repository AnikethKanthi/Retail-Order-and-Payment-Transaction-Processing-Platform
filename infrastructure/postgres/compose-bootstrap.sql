\getenv app_password RETAIL_APP_DB_PASSWORD
\getenv seed_demo RETAIL_SEED_DEMO

SELECT format('CREATE ROLE %I LOGIN', role_name)
FROM unnest(ARRAY['retail_order_app', 'retail_payment_app', 'retail_inventory_app', 'retail_notification_app']) AS roles(role_name)
WHERE NOT EXISTS (SELECT 1 FROM pg_roles WHERE rolname = role_name)
\gexec

SELECT format('ALTER ROLE %I LOGIN PASSWORD %L', role_name, :'app_password')
FROM unnest(ARRAY['retail_order_app', 'retail_payment_app', 'retail_inventory_app', 'retail_notification_app']) AS roles(role_name)
\gexec

\if :seed_demo
INSERT INTO order_service.customers (id, email, display_name)
VALUES ('7f903c1d-b3d7-4c87-9427-89f65331d21e', 'compose-demo@example.test', 'Compose Demo')
ON CONFLICT DO NOTHING;

INSERT INTO inventory_service.inventory (sku, warehouse_code, on_hand_quantity)
VALUES ('DEMO-SKU', 'DEFAULT', 100)
ON CONFLICT (sku, warehouse_code) DO NOTHING;
\endif

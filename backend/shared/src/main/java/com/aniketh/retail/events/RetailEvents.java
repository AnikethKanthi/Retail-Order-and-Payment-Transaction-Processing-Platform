package com.aniketh.retail.events;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

public final class RetailEvents {
    public static final int VERSION = 1;
    public static final String ORDER_CREATED = "order-created.v1";
    public static final String ORDER_STATUS_CHANGED = "order-status-changed.v1";
    public static final String PAYMENT_SUCCESS = "payment-success.v1";
    public static final String PAYMENT_FAILED = "payment-failed.v1";
    public static final String INVENTORY_RESERVED = "inventory-reserved.v1";
    public static final String INVENTORY_FAILED = "inventory-failed.v1";

    private RetailEvents() {
    }

    public record Event(UUID eventId, int version, Instant occurredAt, Payload payload) {
        public Event(Payload payload) {
            this(UUID.randomUUID(), VERSION, Instant.now(), payload);
        }
    }

    public sealed interface Payload permits OrderCreated, OrderStatusChanged, PaymentCompleted, InventoryReserved, InventoryFailed {
        UUID aggregateId();
        String topic();
    }

    public record OrderCreated(UUID orderId, UUID customerId, BigDecimal totalAmount, String currency)
            implements Payload {
        public UUID aggregateId() { return orderId; }
        public String topic() { return ORDER_CREATED; }
    }

    public record OrderStatusChanged(UUID orderId, String status) implements Payload {
        public UUID aggregateId() { return orderId; }
        public String topic() { return ORDER_STATUS_CHANGED; }
    }

    public record PaymentCompleted(UUID paymentId, UUID orderId, BigDecimal amount, String currency, boolean success)
            implements Payload {
        public UUID aggregateId() { return orderId; }
        public String topic() { return success ? PAYMENT_SUCCESS : PAYMENT_FAILED; }
    }

    public record InventoryReserved(UUID reservationId, String sku, String warehouseCode, long quantity)
            implements Payload {
        public UUID aggregateId() { return reservationId; }
        public String topic() { return INVENTORY_RESERVED; }
    }

    public record InventoryFailed(UUID reservationId, String sku, String warehouseCode, long quantity, String reason)
            implements Payload {
        public UUID aggregateId() { return reservationId; }
        public String topic() { return INVENTORY_FAILED; }
    }
}

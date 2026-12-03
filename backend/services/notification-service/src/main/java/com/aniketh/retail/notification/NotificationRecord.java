package com.aniketh.retail.notification;

import java.util.UUID;

record NotificationRecord(UUID eventId, UUID customerId, UUID orderId, UUID sourceId, Kind kind, String message) {
    enum Kind {
        ORDER_CREATED,
        PAYMENT_SUCCESS,
        PAYMENT_FAILED
    }
}

package com.aniketh.retail.notification;

import com.aniketh.retail.events.RetailEvents;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

@Component
class RetailEventNotification {
    private static final Logger LOGGER = LoggerFactory.getLogger(RetailEventNotification.class);
    private final NotificationRepository records;
    private final NotificationOrderClient orders;

    RetailEventNotification(NotificationRepository records, NotificationOrderClient orders) {
        this.records = records;
        this.orders = orders;
    }

    void handle(RetailEvents.Event event) {
        switch (event.payload()) {
            case RetailEvents.OrderCreated order -> save(new NotificationRecord(event.eventId(), order.customerId(),
                    order.orderId(), order.orderId(), NotificationRecord.Kind.ORDER_CREATED,
                    "Your order " + order.orderId() + " was received."));
            case RetailEvents.PaymentCompleted payment -> handlePayment(event, payment);
            default -> LOGGER.debug("Observed retail event {} on {}", event.eventId(), event.payload().topic());
        }
    }

    private void handlePayment(RetailEvents.Event event, RetailEvents.PaymentCompleted payment) {
        var kind = payment.success() ? NotificationRecord.Kind.PAYMENT_SUCCESS : NotificationRecord.Kind.PAYMENT_FAILED;
        if (records.alreadyRecorded(event.eventId(), kind, payment.paymentId())) {
            return;
        }
        String outcome = payment.success() ? "succeeded" : "failed";
        save(new NotificationRecord(event.eventId(), orders.customerFor(payment.orderId()), payment.orderId(),
                payment.paymentId(), kind, "Payment for order " + payment.orderId() + " " + outcome + "."));
    }

    private void save(NotificationRecord record) {
        if (records.insert(record)) {
            LOGGER.info("Recorded simulated notification for event {} ({})", record.eventId(), record.kind());
        }
    }
}

package com.aniketh.retail.notification;

import com.aniketh.retail.events.RetailEventDecoder;
import com.aniketh.retail.events.RetailEvents;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.stereotype.Component;
import org.slf4j.MDC;

@Component
@ConditionalOnProperty(name = "retail.events.enabled", havingValue = "true")
class RetailEventConsumer {
    private final RetailEventDecoder decoder;
    private final RetailEventNotification notifications;

    RetailEventConsumer(ObjectMapper json, RetailEventNotification notifications) {
        this.decoder = new RetailEventDecoder(json);
        this.notifications = notifications;
    }

    @KafkaListener(groupId = "${retail.events.notification-group:retail-notification-v1}", topics = {
            RetailEvents.ORDER_CREATED, RetailEvents.ORDER_STATUS_CHANGED, RetailEvents.PAYMENT_SUCCESS,
            RetailEvents.PAYMENT_FAILED, RetailEvents.INVENTORY_RESERVED, RetailEvents.INVENTORY_FAILED
    })
    public void consume(ConsumerRecord<String, String> record) {
        var event = decoder.decode(record);
        try (var eventId = MDC.putCloseable("eventId", event.eventId().toString());
             var topic = MDC.putCloseable("eventTopic", record.topic())) {
            notifications.handle(event);
        }
    }
}

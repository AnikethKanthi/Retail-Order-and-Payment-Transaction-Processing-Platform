package com.aniketh.retail.notification;

import com.aniketh.retail.events.RetailEventDecoder;
import com.aniketh.retail.events.RetailEvents;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.stereotype.Component;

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
        notifications.handle(decoder.decode(record));
    }
}

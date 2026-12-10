package com.aniketh.retail.order;

import com.aniketh.retail.events.RetailEventDecoder;
import com.aniketh.retail.events.RetailEvents;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.stereotype.Component;
import org.slf4j.MDC;

@Component
@ConditionalOnProperty(name = "retail.checkout.enabled", havingValue = "true")
class CheckoutConsumer {
    private final CheckoutWorkflow workflow;
    private final RetailEventDecoder decoder;

    CheckoutConsumer(CheckoutWorkflow workflow, ObjectMapper json) {
        this.workflow = workflow;
        this.decoder = new RetailEventDecoder(json);
    }

    @KafkaListener(groupId = "retail-checkout-v1", topics = {
            RetailEvents.ORDER_CREATED, RetailEvents.PAYMENT_SUCCESS, RetailEvents.PAYMENT_FAILED
    })
    public void process(ConsumerRecord<String, String> record) {
        var event = decoder.decode(record);
        try (var eventId = MDC.putCloseable("eventId", event.eventId().toString());
             var topic = MDC.putCloseable("eventTopic", record.topic())) {
            switch (event.payload()) {
                case RetailEvents.OrderCreated order -> workflow.start(order);
                case RetailEvents.PaymentCompleted payment -> workflow.complete(payment);
                default -> throw new IllegalStateException("Unexpected checkout event.");
            }
        }
    }
}

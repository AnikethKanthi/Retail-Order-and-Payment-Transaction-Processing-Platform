package com.aniketh.retail.order;

import com.aniketh.retail.events.RetailEventDecoder;
import com.aniketh.retail.events.RetailEvents;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.stereotype.Component;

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
        switch (decoder.decode(record).payload()) {
            case RetailEvents.OrderCreated order -> workflow.start(order);
            case RetailEvents.PaymentCompleted payment -> workflow.complete(payment);
            default -> throw new IllegalStateException("Unexpected checkout event.");
        }
    }
}

package com.aniketh.retail.notification;

import com.aniketh.retail.events.InvalidRetailEventException;
import com.aniketh.retail.events.RetailEvents;
import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.time.Instant;
import java.util.UUID;

@Component
@ConditionalOnProperty(name = "retail.events.enabled", havingValue = "true")
class RetailEventConsumer {
    private final ObjectMapper json;
    private final RetailEventNotification notifications;

    RetailEventConsumer(ObjectMapper json, RetailEventNotification notifications) {
        this.json = json;
        this.notifications = notifications;
    }

    @KafkaListener(groupId = "${retail.events.notification-group:retail-notification-v1}", topics = {
            RetailEvents.ORDER_CREATED, RetailEvents.PAYMENT_SUCCESS, RetailEvents.PAYMENT_FAILED,
            RetailEvents.INVENTORY_RESERVED, RetailEvents.INVENTORY_FAILED
    })
    public void consume(ConsumerRecord<String, String> record) {
        notifications.handle(decode(record));
    }

    private RetailEvents.Event decode(ConsumerRecord<String, String> record) {
        try {
            if (record.value() == null) {
                throw new InvalidRetailEventException("Retail event body is required.");
            }
            Envelope envelope = json.readerFor(Envelope.class).with(
                    DeserializationFeature.FAIL_ON_MISSING_CREATOR_PROPERTIES,
                    DeserializationFeature.FAIL_ON_NULL_CREATOR_PROPERTIES,
                    DeserializationFeature.FAIL_ON_TRAILING_TOKENS,
                    DeserializationFeature.USE_BIG_DECIMAL_FOR_FLOATS).readValue(record.value());
            if (envelope == null || envelope.version() != RetailEvents.VERSION) {
                throw new InvalidRetailEventException("Unsupported retail event version.");
            }
            Class<? extends RetailEvents.Payload> payloadType = switch (record.topic()) {
                case RetailEvents.ORDER_CREATED -> RetailEvents.OrderCreated.class;
                case RetailEvents.PAYMENT_SUCCESS, RetailEvents.PAYMENT_FAILED -> RetailEvents.PaymentCompleted.class;
                case RetailEvents.INVENTORY_RESERVED -> RetailEvents.InventoryReserved.class;
                case RetailEvents.INVENTORY_FAILED -> RetailEvents.InventoryFailed.class;
                default -> throw new InvalidRetailEventException("Unknown retail event topic.");
            };
            RetailEvents.Payload payload = json.readerFor(payloadType).with(
                    DeserializationFeature.FAIL_ON_MISSING_CREATOR_PROPERTIES,
                    DeserializationFeature.FAIL_ON_NULL_CREATOR_PROPERTIES).readValue(envelope.payload().traverse(json));
            if (payload == null || !payload.topic().equals(record.topic())
                    || !payload.aggregateId().toString().equals(record.key())) {
                throw new InvalidRetailEventException("Retail event topic or aggregate key does not match.");
            }
            return new RetailEvents.Event(envelope.eventId(), envelope.version(), envelope.occurredAt(), payload);
        } catch (IOException exception) {
            throw new InvalidRetailEventException("Retail event JSON does not match the versioned contract.");
        }
    }

    private record Envelope(UUID eventId, int version, Instant occurredAt, JsonNode payload) {
    }
}

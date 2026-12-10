package com.aniketh.retail.notification;

import com.aniketh.retail.events.RetailEvents;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.apache.kafka.common.serialization.StringDeserializer;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.kafka.core.DefaultKafkaConsumerFactory;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.kafka.test.EmbeddedKafkaBroker;
import org.springframework.kafka.test.context.EmbeddedKafka;
import org.springframework.kafka.test.utils.KafkaTestUtils;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;

import java.math.BigDecimal;
import java.time.Duration;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.*;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.NONE, properties = {
        "retail.events.enabled=true",
        "spring.autoconfigure.exclude=org.springframework.boot.autoconfigure.jdbc.DataSourceAutoConfiguration",
        "spring.kafka.admin.fail-fast=true",
        "retail.events.partitions=1",
        "retail.events.retry.max-elapsed-ms=1500"
})
@EmbeddedKafka(kraft = true)
@DirtiesContext
class KafkaCommunicationTest {
    @Autowired KafkaTemplate<String, String> kafka;
    @Autowired ObjectMapper json;
    @Autowired EmbeddedKafkaBroker broker;
    @MockitoSpyBean RetailEventNotification notifications;
    @MockitoBean NotificationRepository records;
    @MockitoBean NotificationOrderClient orders;

    @Test
    void consumesAllContractsRetriesTransientErrorsAndRoutesFailuresToDeadLetterTopic() throws Exception {
        UUID order = UUID.randomUUID();
        UUID reservation = UUID.randomUUID();
        var payloads = List.of(
                new RetailEvents.OrderCreated(order, UUID.randomUUID(), BigDecimal.TEN, "USD"),
                new RetailEvents.PaymentCompleted(UUID.randomUUID(), order, BigDecimal.TEN, "USD", true),
                new RetailEvents.PaymentCompleted(UUID.randomUUID(), order, BigDecimal.TEN, "USD", false),
                new RetailEvents.InventoryReserved(reservation, "SKU", "WH", 2),
                new RetailEvents.InventoryFailed(reservation, "SKU", "WH", 2, "INSUFFICIENT_STOCK"));
        for (var payload : payloads) {
            var event = new RetailEvents.Event(payload);
            publish(event);
            verify(notifications, timeout(10000)).handle(event);
        }

        var recovering = new RetailEvents.Event(payloads.getFirst());
        doThrow(new IllegalStateException("Transient failure")).doNothing().when(notifications).handle(recovering);
        publish(recovering);
        verify(notifications, timeout(10000).times(2)).handle(recovering);

        var permanent = new RetailEvents.Event(payloads.getFirst());
        doThrow(new IllegalStateException("Permanent failure")).when(notifications).handle(permanent);
        String dlt = RetailEvents.ORDER_CREATED + ".dlt";
        var config = KafkaTestUtils.consumerProps("dlt-test", "false", broker);
        try (var consumer = new DefaultKafkaConsumerFactory<>(config, new StringDeserializer(), new StringDeserializer())
                .createConsumer()) {
            consumer.subscribe(List.of(dlt));
            String permanentJson = publish(permanent);
            assertThat(KafkaTestUtils.getSingleRecord(consumer, dlt, Duration.ofSeconds(15)).value())
                    .isEqualTo(permanentJson);
            verify(notifications, times(3)).handle(permanent);

            kafka.send(RetailEvents.ORDER_CREATED, order.toString(), "malformed JSON").get(10, TimeUnit.SECONDS);
            assertThat(KafkaTestUtils.getSingleRecord(consumer, dlt, Duration.ofSeconds(15)).value())
                    .isEqualTo("malformed JSON");
        }
    }

    private String publish(RetailEvents.Event event) throws Exception {
        String body = json.writeValueAsString(event);
        kafka.send(event.payload().topic(), event.payload().aggregateId().toString(), body).get(10, TimeUnit.SECONDS);
        return body;
    }
}

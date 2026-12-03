package com.aniketh.retail.notification;

import com.aniketh.retail.events.RetailEvents;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.apache.kafka.clients.admin.AdminClient;
import org.apache.kafka.common.TopicPartition;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.kafka.test.EmbeddedKafkaBroker;
import org.springframework.kafka.test.context.EmbeddedKafka;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.bean.override.mockito.MockitoBean;

import java.math.BigDecimal;
import java.time.Duration;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.*;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.NONE, properties = {
        "retail.events.enabled=true", "retail.events.partitions=1", "spring.kafka.admin.fail-fast=true"
})
@EmbeddedKafka(kraft = true)
@DirtiesContext
@EnabledIfEnvironmentVariable(named = "NOTIFICATION_DB_TEST", matches = "true")
class NotificationPostgresTest {
    @Autowired KafkaTemplate<String, String> kafka;
    @Autowired ObjectMapper json;
    @Autowired EmbeddedKafkaBroker broker;
    @Autowired JdbcTemplate jdbc;
    @MockitoBean NotificationOrderClient orders;

    @Test
    void persistsThreeSimulatedNotificationsAndDeduplicatesRedelivery() throws Exception {
        UUID orderId = UUID.randomUUID();
        UUID customerId = UUID.randomUUID();
        when(orders.customerFor(orderId)).thenThrow(new IllegalStateException("Temporary lookup failure"))
                .thenReturn(customerId);
        var order = new RetailEvents.OrderCreated(orderId, customerId, BigDecimal.TEN, "USD");
        var failed = new RetailEvents.PaymentCompleted(UUID.randomUUID(), orderId, BigDecimal.TEN, "USD", false);
        var successful = new RetailEvents.PaymentCompleted(UUID.randomUUID(), orderId, BigDecimal.TEN, "USD", true);

        try (var admin = AdminClient.create(Map.of("bootstrap.servers", broker.getBrokersAsString()))) {
            // Payment can arrive first because the topics have separate partitions.
            var failedEvent = new RetailEvents.Event(failed);
            publishAndAwait(admin, failedEvent);
            publishAndAwait(admin, failedEvent);
            publishAndAwait(admin, new RetailEvents.Event(failed));
            publishAndAwait(admin, new RetailEvents.Event(order));
            publishAndAwait(admin, new RetailEvents.Event(order));
            publishAndAwait(admin, new RetailEvents.Event(successful));
        }

        var saved = jdbc.queryForList("""
                SELECT kind, customer_id, delivery_status, message
                FROM notification_service.notifications WHERE order_id = ?
                """, orderId);
        assertThat(saved).hasSize(3).allSatisfy(row -> {
            assertThat(row.get("customer_id")).isEqualTo(customerId);
            assertThat(row.get("delivery_status")).isEqualTo("SIMULATED");
            assertThat(row.get("message").toString()).contains(orderId.toString());
        });
        assertThat(saved).extracting(row -> row.get("kind"))
                .containsExactlyInAnyOrder("ORDER_CREATED", "PAYMENT_SUCCESS", "PAYMENT_FAILED");
        verify(orders, times(3)).customerFor(orderId);
    }

    private void publishAndAwait(AdminClient admin, RetailEvents.Event event) throws Exception {
        var result = kafka.send(event.payload().topic(), event.payload().aggregateId().toString(),
                json.writeValueAsString(event)).get(10, TimeUnit.SECONDS).getRecordMetadata();
        var partition = new TopicPartition(result.topic(), result.partition());
        long deadline = System.nanoTime() + Duration.ofSeconds(15).toNanos();
        while (System.nanoTime() < deadline) {
            var offset = admin.listConsumerGroupOffsets("retail-notification-v1").partitionsToOffsetAndMetadata()
                    .get(5, TimeUnit.SECONDS).get(partition);
            if (offset != null && offset.offset() > result.offset()) {
                return;
            }
            Thread.sleep(100);
        }
        throw new AssertionError("Notification consumer did not commit the event offset.");
    }
}

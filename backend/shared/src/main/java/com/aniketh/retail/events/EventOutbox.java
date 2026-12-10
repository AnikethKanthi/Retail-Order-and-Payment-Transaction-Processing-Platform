package com.aniketh.retail.events;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.event.EventListener;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

import java.util.UUID;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

class EventOutbox {
    private static final Logger LOGGER = LoggerFactory.getLogger(EventOutbox.class);
    private final JdbcClient jdbc;
    private final ObjectMapper json;
    private final KafkaTemplate<String, String> kafka;
    private final TransactionTemplate transactions;
    private final String table;

    EventOutbox(JdbcClient jdbc, ObjectMapper json, KafkaTemplate<String, String> kafka,
                TransactionTemplate transactions, String schema) {
        this.jdbc = jdbc;
        this.json = json;
        this.kafka = kafka;
        this.transactions = transactions;
        this.table = switch (schema) {
            case "order_service", "payment_service", "inventory_service" -> schema + ".event_outbox";
            default -> throw new IllegalArgumentException("Invalid event outbox schema.");
        };
    }

    @EventListener
    @Transactional(propagation = Propagation.MANDATORY)
    public void enqueue(RetailEvents.Event event) {
        try {
            jdbc.sql("INSERT INTO " + table + " (id, topic, message_key, body) VALUES (:id, :topic, :key, :body)")
                    .param("id", event.eventId()).param("topic", event.payload().topic())
                    .param("key", event.payload().aggregateId().toString())
                    .param("body", json.writeValueAsString(event)).update();
        } catch (JsonProcessingException exception) {
            throw new IllegalStateException("Could not encode retail event.", exception);
        }
    }

    @Scheduled(fixedDelayString = "${retail.events.poll-ms:1000}")
    public void relay() {
        for (int i = 0; i < 20; i++) {
            if (!Boolean.TRUE.equals(transactions.execute(status -> relayOne()))) {
                return;
            }
        }
    }

    private boolean relayOne() {
        var pending = jdbc.sql("""
                SELECT id, topic, message_key, body FROM %s
                WHERE next_attempt_at <= statement_timestamp()
                ORDER BY created_at, id LIMIT 1 FOR UPDATE SKIP LOCKED
                """.formatted(table)).query(OutboxMessage.class).optional();

        if (pending.isEmpty()) {
            return false;
        }
        var message = pending.get();
        try {
            kafka.send(message.topic(), message.messageKey(), message.body()).get(12, TimeUnit.SECONDS);
        } catch (InterruptedException exception) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("Interrupted while publishing retail event.", exception);
        } catch (ExecutionException | TimeoutException | RuntimeException exception) {
            LOGGER.atWarn().addKeyValue("eventId", message.id()).addKeyValue("eventTopic", message.topic())
                    .setCause(exception).log("Retail event publication failed; retry scheduled");
            jdbc.sql("""
                    UPDATE %s SET attempt_count = attempt_count + 1,
                        next_attempt_at = statement_timestamp() +
                            make_interval(secs => LEAST(300, 5 * (1 << LEAST(attempt_count, 6))))
                    WHERE id = :id
                    """.formatted(table))
                    .param("id", message.id()).update();
            return false;
        }
        jdbc.sql("DELETE FROM " + table + " WHERE id = :id").param("id", message.id()).update();
        return true;
    }

    private record OutboxMessage(UUID id, String topic, String messageKey, String body) {
    }
}

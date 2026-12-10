package com.aniketh.retail.events;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.apache.kafka.clients.admin.NewTopic;
import org.apache.kafka.common.TopicPartition;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.kafka.config.TopicBuilder;
import org.springframework.kafka.core.KafkaAdmin;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.kafka.listener.DeadLetterPublishingRecoverer;
import org.springframework.kafka.listener.DefaultErrorHandler;
import org.springframework.scheduling.annotation.EnableScheduling;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.util.backoff.ExponentialBackOff;

import java.util.List;
import java.util.stream.Stream;

@Configuration(proxyBeanMethods = false)
@ConditionalOnProperty(name = "retail.events.enabled", havingValue = "true")
public class RetailKafkaConfiguration {
    @Bean
    KafkaAdmin.NewTopics retailTopics(@Value("${retail.events.partitions:3}") int partitions,
                                      @Value("${retail.events.replicas:1}") int replicas) {
        var sourceTopics = List.of(RetailEvents.ORDER_CREATED, RetailEvents.ORDER_STATUS_CHANGED, RetailEvents.PAYMENT_SUCCESS,
                RetailEvents.PAYMENT_FAILED, RetailEvents.INVENTORY_RESERVED, RetailEvents.INVENTORY_FAILED);
        return new KafkaAdmin.NewTopics(sourceTopics.stream()
                .flatMap(topic -> Stream.of(topic, topic + ".dlt"))
                .map(topic -> TopicBuilder.name(topic).partitions(partitions).replicas(replicas).build())
                .toArray(NewTopic[]::new));
    }

    @Bean
    DefaultErrorHandler retailKafkaErrorHandler(KafkaTemplate<String, String> kafka,
            @Value("${retail.events.retry.initial-ms:500}") long initialDelay,
            @Value("${retail.events.retry.multiplier:2}") double multiplier,
            @Value("${retail.events.retry.max-ms:5000}") long maxDelay,
            @Value("${retail.events.retry.max-elapsed-ms:15000}") long maxElapsed) {
        if (initialDelay < 1 || multiplier < 1 || maxDelay < initialDelay || maxElapsed < initialDelay) {
            throw new IllegalArgumentException("Invalid retail event retry backoff configuration.");
        }
        var recoverer = new DeadLetterPublishingRecoverer(kafka,
                (record, exception) -> new TopicPartition(record.topic() + ".dlt", record.partition()));
        recoverer.setFailIfSendResultIsError(true);
        var backOff = new ExponentialBackOff(initialDelay, multiplier);
        backOff.setMaxInterval(maxDelay);
        backOff.setMaxElapsedTime(maxElapsed);
        var handler = new DefaultErrorHandler(recoverer, backOff);
        handler.addNotRetryableExceptions(InvalidRetailEventException.class);
        return handler;
    }

    @Configuration(proxyBeanMethods = false)
    @EnableScheduling
    @ConditionalOnProperty(name = {"retail.events.enabled", "retail.events.outbox-schema"})
    static class OutboxConfiguration {
        @Bean
        EventOutbox eventOutbox(JdbcClient jdbc, ObjectMapper json, KafkaTemplate<String, String> kafka,
                                PlatformTransactionManager transactions,
                                @Value("${retail.events.outbox-schema}") String schema) {
            return new EventOutbox(jdbc, json, kafka, new TransactionTemplate(transactions), schema);
        }
    }
}

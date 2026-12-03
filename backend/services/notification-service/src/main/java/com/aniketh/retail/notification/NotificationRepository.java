package com.aniketh.retail.notification;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

import java.util.UUID;

@Repository
class NotificationRepository {
    private final JdbcClient jdbc;

    NotificationRepository(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    boolean alreadyRecorded(UUID eventId, NotificationRecord.Kind kind, UUID sourceId) {
        return jdbc.sql("""
                SELECT EXISTS (SELECT 1 FROM notification_service.notifications
                    WHERE event_id = :eventId OR (kind = :kind AND source_id = :sourceId))
                """).param("eventId", eventId).param("kind", kind.name()).param("sourceId", sourceId)
                .query(Boolean.class).single();
    }

    boolean insert(NotificationRecord record) {
        return jdbc.sql("""
                INSERT INTO notification_service.notifications
                    (event_id, customer_id, order_id, source_id, kind, message)
                VALUES (:eventId, :customerId, :orderId, :sourceId, :kind, :message)
                ON CONFLICT DO NOTHING
                """).param("eventId", record.eventId()).param("customerId", record.customerId())
                .param("orderId", record.orderId()).param("sourceId", record.sourceId())
                .param("kind", record.kind().name()).param("message", record.message()).update() == 1;
    }
}

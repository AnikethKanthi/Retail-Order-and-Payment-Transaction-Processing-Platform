package com.aniketh.retail.notification;

import com.aniketh.retail.events.RetailEvents;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

@Component
class RetailEventNotification {
    private static final Logger LOGGER = LoggerFactory.getLogger(RetailEventNotification.class);

    void handle(RetailEvents.Event event) {
        LOGGER.info("Received retail event {} on {}", event.eventId(), event.payload().topic());
    }
}

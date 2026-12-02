package com.aniketh.retail.payment;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.dao.DataAccessException;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Component;
import org.springframework.transaction.event.TransactionalEventListener;

import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.Base64;
import java.util.Optional;
import java.util.UUID;

@Component
class PaymentRetryCache {
    private static final Logger LOGGER = LoggerFactory.getLogger(PaymentRetryCache.class);
    private final StringRedisTemplate redis;
    private final boolean enabled;
    private final Duration ttl;

    PaymentRetryCache(StringRedisTemplate redis,
                      @Value("${retail.redis.enabled:false}") boolean enabled,
                      @Value("${retail.redis.payment-retry-ttl:10m}") Duration ttl) {
        if (ttl.toMillis() <= 0) {
            throw new IllegalArgumentException("Payment retry TTL must be positive.");
        }
        this.redis = redis;
        this.enabled = enabled;
        this.ttl = ttl;
    }

    Optional<UUID> find(String requestKey) {
        if (!enabled) {
            return Optional.empty();
        }
        try {
            return Optional.ofNullable(redis.opsForValue().get(key(requestKey))).map(UUID::fromString);
        } catch (DataAccessException | IllegalArgumentException exception) {
            LOGGER.debug("Payment retry cache lookup failed", exception);
            return Optional.empty();
        }
    }

    @TransactionalEventListener
    public void remember(CommittedKey event) {
        if (!enabled) {
            return;
        }
        try {
            redis.opsForValue().set(key(event.requestKey()), event.paymentId().toString(), ttl);
        } catch (DataAccessException exception) {
            LOGGER.debug("Payment retry cache write failed", exception);
        }
    }

    static String key(String requestKey) {
        return "retail:payment:idempotency:v1:" + Base64.getUrlEncoder().withoutPadding()
                .encodeToString(requestKey.getBytes(StandardCharsets.UTF_8));
    }

    record CommittedKey(String requestKey, UUID paymentId) {
    }
}

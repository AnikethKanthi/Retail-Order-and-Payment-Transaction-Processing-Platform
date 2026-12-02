package com.aniketh.retail.payment;

import org.junit.jupiter.api.Test;
import org.springframework.data.redis.RedisConnectionFailureException;
import org.springframework.data.redis.core.StringRedisTemplate;

import java.time.Duration;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.*;

class PaymentRetryCacheTest {
    @Test
    void readAndWriteTolerateUnavailableRedis() {
        var redis = mock(StringRedisTemplate.class);
        when(redis.opsForValue()).thenThrow(new RedisConnectionFailureException("Redis offline"));
        var cache = new PaymentRetryCache(redis, true, Duration.ofMinutes(1));

        assertThat(cache.find("request")).isEmpty();
        cache.remember(new PaymentRetryCache.CommittedKey("request", UUID.randomUUID()));
    }
}

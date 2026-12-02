package com.aniketh.retail.inventory;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.springframework.data.redis.RedisConnectionFailureException;
import org.springframework.data.redis.core.StringRedisTemplate;

import java.time.Duration;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.*;

class StockCacheTest {
    @Test
    void lookupAndInvalidationTolerateUnavailableRedis() {
        var redis = mock(StringRedisTemplate.class);
        when(redis.opsForValue()).thenThrow(new RedisConnectionFailureException("Redis offline"));
        var cache = new StockCache(redis, new ObjectMapper(), true, Duration.ofSeconds(10));
        var database = new Stock(UUID.randomUUID(), "A", "WH", 5, 2, 3);

        assertThat(cache.lookup("A", "WH", () -> database)).isEqualTo(database);
        cache.invalidate(new StockCache.StockChanged("A", "WH"));
    }
}

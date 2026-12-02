package com.aniketh.retail.inventory;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.dao.DataAccessException;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.DefaultRedisScript;
import org.springframework.stereotype.Component;
import org.springframework.transaction.event.TransactionalEventListener;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.Base64;
import java.util.List;
import java.util.UUID;
import java.util.function.Supplier;

@Component
class StockCache {
    private static final Logger LOGGER = LoggerFactory.getLogger(StockCache.class);
    private static final DefaultRedisScript<Long> FILL_IF_UNCHANGED = new DefaultRedisScript<>("""
            local current = redis.call('GET', KEYS[1]) or ''
            if current ~= ARGV[1] then return 0 end
            redis.call('PSETEX', KEYS[1], ARGV[3], ARGV[2])
            return 1
            """, Long.class);
    private final StringRedisTemplate redis;
    private final ObjectMapper json;
    private final boolean enabled;
    private final Duration ttl;

    StockCache(StringRedisTemplate redis, ObjectMapper json,
               @Value("${retail.redis.enabled:false}") boolean enabled,
               @Value("${retail.redis.stock-ttl:15s}") Duration ttl) {
        if (ttl.toMillis() <= 0) {
            throw new IllegalArgumentException("Stock cache TTL must be positive.");
        }
        this.redis = redis;
        this.json = json;
        this.enabled = enabled;
        this.ttl = ttl;
    }

    Stock lookup(String sku, String warehouse, Supplier<Stock> load) {
        if (!enabled || TransactionSynchronizationManager.isActualTransactionActive()) {
            return load.get();
        }
        String key = key(sku, warehouse);
        String observed;
        try {
            observed = redis.opsForValue().get(key);
        } catch (DataAccessException exception) {
            LOGGER.debug("Stock cache lookup failed", exception);
            return load.get();
        }
        if (observed != null && !observed.startsWith("!")) {
            try {
                Stock cached = json.readValue(observed, Stock.class);
                if (cached != null && cached.id() != null
                        && sku.equals(cached.sku()) && warehouse.equals(cached.warehouseCode())
                        && cached.reservedQuantity() >= 0 && cached.onHandQuantity() >= cached.reservedQuantity()
                        && cached.availableQuantity() == cached.onHandQuantity() - cached.reservedQuantity()) {
                    return cached;
                }
            } catch (JsonProcessingException exception) {
                LOGGER.debug("Ignoring invalid stock cache entry");
            }
        }

        Stock stock = load.get();
        try {
            // An intervening invalidation changes the observed value and rejects this fill.
            redis.execute(FILL_IF_UNCHANGED, List.of(key), observed == null ? "" : observed,
                    json.writeValueAsString(stock), Long.toString(ttl.toMillis()));
        } catch (DataAccessException | JsonProcessingException exception) {
            LOGGER.debug("Stock cache fill failed", exception);
        }
        return stock;
    }

    @TransactionalEventListener
    public void invalidate(StockChanged event) {
        if (!enabled) {
            return;
        }
        try {
            // Keep the invalidation marker long enough to fence normal in-flight reads.
            redis.opsForValue().set(key(event.sku(), event.warehouse()), "!" + UUID.randomUUID(),
                    ttl.plusMinutes(1));
        } catch (DataAccessException exception) {
            LOGGER.debug("Stock cache invalidation failed", exception);
        }
    }

    private static String key(String sku, String warehouse) {
        var encoder = Base64.getUrlEncoder().withoutPadding();
        return "retail:inventory:stock:v1:" + encoder.encodeToString(sku.getBytes(StandardCharsets.UTF_8))
                + ":" + encoder.encodeToString(warehouse.getBytes(StandardCharsets.UTF_8));
    }

    record StockChanged(String sku, String warehouse) {
    }
}

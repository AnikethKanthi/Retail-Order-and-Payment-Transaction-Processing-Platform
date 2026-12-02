package com.aniketh.retail.inventory;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Duration;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.NONE, properties = "retail.redis.enabled=true")
@EnabledIfEnvironmentVariable(named = "RETAIL_REDIS_TEST", matches = "true")
class StockRedisIntegrationTest {
    @Autowired InventoryService inventory;
    @Autowired StockCache cache;
    @Autowired JdbcTemplate jdbc;
    @Autowired StringRedisTemplate redis;
    @Autowired ObjectMapper json;
    @Autowired TransactionTemplate transactions;

    @Test
    void reloadsAfterExpirationAndKeepsLiveAvailabilityInPostgres() throws Exception {
        String sku = seed();
        var expiring = new StockCache(redis, json, true, Duration.ofSeconds(2));
        var initial = expiring.lookup(sku, "WH", () -> inventory.liveStock(sku, "WH"));
        jdbc.update("UPDATE inventory_service.inventory SET on_hand_quantity = 6 WHERE id = ?", initial.id());

        assertThat(expiring.lookup(sku, "WH", () -> inventory.liveStock(sku, "WH")).onHandQuantity())
                .isEqualTo(5);
        assertThat(inventory.liveStock(sku, "WH").onHandQuantity()).isEqualTo(6);

        long deadline = System.nanoTime() + Duration.ofSeconds(8).toNanos();
        Stock reloaded;
        do {
            Thread.sleep(100);
            reloaded = expiring.lookup(sku, "WH", () -> inventory.liveStock(sku, "WH"));
        } while (reloaded.onHandQuantity() != 6 && System.nanoTime() < deadline);
        assertThat(reloaded.onHandQuantity()).isEqualTo(6);
    }

    @Test
    void invalidatesAfterReserveReleaseAndDeductButNotAfterRollback() {
        String sku = seed();
        UUID id = UUID.randomUUID();
        var request = new ReserveRequest(sku, "WH", 2L);
        assertThat(inventory.stock(sku, "WH").availableQuantity()).isEqualTo(5);

        transactions.executeWithoutResult(status -> {
            inventory.reserve(id, request);
            status.setRollbackOnly();
        });
        assertThat(cache.lookup(sku, "WH", () -> { throw new AssertionError("Rollback evicted stock"); })
                .availableQuantity()).isEqualTo(5);

        inventory.reserve(id, request);
        assertThat(inventory.stock(sku, "WH").availableQuantity()).isEqualTo(3);
        inventory.finish(id, Reservation.Status.RELEASED);
        assertThat(inventory.stock(sku, "WH").reservedQuantity()).isZero();

        UUID consumed = UUID.randomUUID();
        inventory.reserve(consumed, request);
        assertThat(inventory.stock(sku, "WH").onHandQuantity()).isEqualTo(5);
        inventory.finish(consumed, Reservation.Status.DEDUCTED);
        assertThat(inventory.stock(sku, "WH").onHandQuantity()).isEqualTo(3);
    }

    @Test
    void staleReadCannotRepopulateCacheAfterConcurrentInvalidation() {
        String sku = seed();
        var snapshot = cache.lookup(sku, "WH", () -> {
            var before = inventory.liveStock(sku, "WH");
            inventory.reserve(UUID.randomUUID(), new ReserveRequest(sku, "WH", 2L));
            return before;
        });

        assertThat(snapshot.availableQuantity()).isEqualTo(5);
        assertThat(inventory.stock(sku, "WH").availableQuantity()).isEqualTo(3);
    }

    private String seed() {
        String sku = UUID.randomUUID().toString();
        jdbc.update("INSERT INTO inventory_service.inventory (sku, warehouse_code, on_hand_quantity) VALUES (?, 'WH', 5)", sku);
        return sku;
    }
}

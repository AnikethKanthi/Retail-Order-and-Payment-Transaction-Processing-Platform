package com.aniketh.retail.order;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientResponseException;

import java.math.BigDecimal;
import java.net.http.HttpClient;
import java.time.Duration;
import java.util.UUID;

@Component
class CheckoutClients {
    private final RestClient inventory;
    private final RestClient payment;

    CheckoutClients(RestClient.Builder builder,
                    @Value("${retail.checkout.inventory-url:http://localhost:8083}") String inventoryUrl,
                    @Value("${retail.checkout.payment-url:http://localhost:8082}") String paymentUrl) {
        var factory = new JdkClientHttpRequestFactory(HttpClient.newBuilder()
                .connectTimeout(Duration.ofSeconds(2)).build());
        factory.setReadTimeout(Duration.ofSeconds(3));
        inventory = builder.clone().baseUrl(inventoryUrl).requestFactory(factory).build();
        payment = builder.clone().baseUrl(paymentUrl).requestFactory(factory).build();
    }

    boolean reserve(UUID id, String sku, String warehouse, int quantity) {
        try {
            var result = inventory.put().uri("/api/inventory/reservations/{id}", id)
                    .body(new ReserveRequest(sku, warehouse, quantity)).retrieve().body(ReservationResult.class);
            if (result == null || !id.equals(result.id())) {
                throw new IllegalStateException("Inventory returned an invalid reservation.");
            }
            if ("DEDUCTED".equals(result.status())) {
                throw new IllegalStateException("Reservation was already deducted before checkout initiation.");
            }
            return "RESERVED".equals(result.status());
        } catch (RestClientResponseException exception) {
            int status = exception.getStatusCode().value();
            if (status == 404 || status == 409) {
                return false;
            }
            throw exception;
        }
    }

    void finish(UUID id, boolean deduct, boolean allowMissing) {
        try {
            inventory.post().uri("/api/inventory/reservations/{id}/{operation}", id, deduct ? "deduct" : "release")
                    .retrieve().toBodilessEntity();
        } catch (RestClientResponseException exception) {
            if (!allowMissing || exception.getStatusCode().value() != 404) {
                throw exception;
            }
        }
    }

    UUID initiate(UUID orderId, BigDecimal amount, String currency) {
        var result = payment.post().uri("/api/payments").header("Idempotency-Key", "checkout-" + orderId)
                .body(new PaymentRequest(orderId, amount, currency)).retrieve().body(PaymentResult.class);
        if (result == null || result.id() == null || !orderId.equals(result.orderId())) {
            throw new IllegalStateException("Payment service returned an invalid payment.");
        }
        return result.id();
    }

    private record ReserveRequest(String sku, String warehouseCode, int quantity) {
    }

    private record ReservationResult(UUID id, String status) {
    }

    private record PaymentRequest(UUID orderId, BigDecimal amount, String currency) {
    }

    private record PaymentResult(UUID id, UUID orderId) {
    }
}

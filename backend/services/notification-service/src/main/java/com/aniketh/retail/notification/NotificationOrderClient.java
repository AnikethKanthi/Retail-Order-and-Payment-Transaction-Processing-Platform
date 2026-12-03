package com.aniketh.retail.notification;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;

import java.net.http.HttpClient;
import java.time.Duration;
import java.util.UUID;

@Component
class NotificationOrderClient {
    private final RestClient orders;

    NotificationOrderClient(RestClient.Builder builder,
                            @Value("${notification.order-service-url}") String baseUrl) {
        var factory = new JdkClientHttpRequestFactory(HttpClient.newBuilder()
                .connectTimeout(Duration.ofSeconds(2)).build());
        factory.setReadTimeout(Duration.ofSeconds(3));
        this.orders = builder.baseUrl(baseUrl).requestFactory(factory).build();
    }

    UUID customerFor(UUID orderId) {
        var order = orders.get().uri("/api/orders/{id}", orderId).retrieve().body(OrderCustomer.class);
        if (order == null || !orderId.equals(order.id()) || order.customerId() == null) {
            throw new IllegalStateException("Order Service returned invalid notification recipient data.");
        }
        return order.customerId();
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    private record OrderCustomer(UUID id, UUID customerId) {
    }
}

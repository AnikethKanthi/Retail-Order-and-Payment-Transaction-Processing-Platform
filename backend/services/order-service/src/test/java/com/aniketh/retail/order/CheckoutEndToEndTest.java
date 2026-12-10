package com.aniketh.retail.order;

import com.aniketh.retail.events.RetailEvents;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.apache.kafka.clients.admin.AdminClient;
import org.apache.kafka.clients.admin.OffsetSpec;
import org.apache.kafka.common.TopicPartition;
import org.apache.kafka.common.serialization.StringDeserializer;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.kafka.core.DefaultKafkaConsumerFactory;
import org.springframework.kafka.test.EmbeddedKafkaBroker;
import org.springframework.kafka.test.context.EmbeddedKafka;
import org.springframework.kafka.test.utils.KafkaTestUtils;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.math.BigDecimal;
import java.net.ServerSocket;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT, properties = {
        "retail.checkout.enabled=true", "retail.events.enabled=true", "retail.events.partitions=1",
        "retail.events.poll-ms=100", "spring.kafka.admin.fail-fast=true"
})
@EmbeddedKafka(kraft = true)
@DirtiesContext
@EnabledIfEnvironmentVariable(named = "CHECKOUT_E2E_TEST", matches = "true")
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class CheckoutEndToEndTest {
    private static final int INVENTORY_PORT = freePort();
    private static final int PAYMENT_PORT = freePort();

    @LocalServerPort int orderPort;
    @Autowired EmbeddedKafkaBroker broker;
    @Autowired KafkaTemplate<String, String> kafka;
    @Autowired ObjectMapper json;
    @Autowired JdbcTemplate jdbc;
    @TempDir static Path logs;

    private Process inventoryProcess;
    private Process paymentProcess;
    private RestClient orders;
    private RestClient payments;
    private RestClient inventory;

    @DynamicPropertySource
    static void serviceUrls(DynamicPropertyRegistry properties) {
        properties.add("retail.checkout.inventory-url", () -> url(INVENTORY_PORT));
        properties.add("retail.checkout.payment-url", () -> url(PAYMENT_PORT));
    }

    @BeforeAll
    void startOtherServices() throws Exception {
        orders = RestClient.create(url(orderPort));
        inventory = RestClient.create(url(INVENTORY_PORT));
        payments = RestClient.create(url(PAYMENT_PORT));
        inventoryProcess = start("INVENTORY", INVENTORY_PORT);
        paymentProcess = start("PAYMENT", PAYMENT_PORT);
        await(() -> healthy(inventory));
        await(() -> healthy(payments));
    }

    @AfterAll
    void stopOtherServices() throws InterruptedException {
        for (Process process : new Process[]{inventoryProcess, paymentProcess}) {
            if (process != null && process.isAlive()) {
                process.destroy();
                if (!process.waitFor(5, TimeUnit.SECONDS)) {
                    process.destroyForcibly().waitFor(5, TimeUnit.SECONDS);
                }
            }
        }
    }

    @Test
    void successfulPaymentDeductsStockAndConfirmsOrder() throws Exception {
        var checkout = createCheckout();
        UUID payment = pendingPayment(checkout.orderId());
        stock(checkout.sku(), 5, 2, 3);

        simulate(payment, "SUCCESS");
        await(() -> "CONFIRMED".equals(orderStatus(checkout.orderId())));
        stock(checkout.sku(), 3, 0, 3);
        assertStatusEvent(checkout.orderId(), "CONFIRMED");
    }

    @Test
    void failedPaymentReleasesStockAndFailsOrder() throws Exception {
        var checkout = createCheckout();
        UUID payment = pendingPayment(checkout.orderId());
        stock(checkout.sku(), 5, 2, 3);

        simulate(payment, "FAILED");
        await(() -> "FAILED".equals(orderStatus(checkout.orderId())));
        stock(checkout.sku(), 5, 0, 5);
        assertStatusEvent(checkout.orderId(), "FAILED");
    }

    @Test
    void repeatedMessagesDoNotCreateAnotherPaymentOrDeductStockTwice() throws Exception {
        var checkout = createCheckout();
        UUID payment = pendingPayment(checkout.orderId());
        var created = new RetailEvents.Event(new RetailEvents.OrderCreated(checkout.orderId(), checkout.customer(),
                BigDecimal.TEN, "USD"));
        publishAndWaitForCheckout(created);
        publishAndWaitForCheckout(created);
        assertThat(paymentList(checkout.orderId()).size()).isEqualTo(1);
        stock(checkout.sku(), 5, 2, 3);

        simulate(payment, "SUCCESS");
        await(() -> "CONFIRMED".equals(orderStatus(checkout.orderId())));
        var completed = new RetailEvents.Event(new RetailEvents.PaymentCompleted(
                payment, checkout.orderId(), BigDecimal.TEN, "USD", true));
        publishAndWaitForCheckout(completed);
        publishAndWaitForCheckout(completed);
        stock(checkout.sku(), 3, 0, 3);
        assertThat(paymentList(checkout.orderId()).size()).isEqualTo(1);
    }

    @Test
    void repeatedPaymentRequestReturnsOriginalPayment() throws Exception {
        var checkout = createCheckout();
        UUID paymentId = pendingPayment(checkout.orderId());
        var replay = payments.post().uri("/api/payments")
                .header("Idempotency-Key", "checkout-" + checkout.orderId())
                .body(Map.of("orderId", checkout.orderId(), "amount", BigDecimal.TEN, "currency", "USD"))
                .retrieve().body(JsonNode.class);

        assertThat(replay.path("id").asText()).isEqualTo(paymentId.toString());
        assertThat(paymentList(checkout.orderId()).size()).isEqualTo(1);
        stock(checkout.sku(), 5, 2, 3);
    }

    @Test
    void pendingCheckoutRecoversAfterPaymentServiceRestart() throws Exception {
        var checkout = createCheckout();
        UUID paymentId = pendingPayment(checkout.orderId());
        paymentProcess.destroy();
        if (!paymentProcess.waitFor(5, TimeUnit.SECONDS)) {
            paymentProcess.destroyForcibly().waitFor(5, TimeUnit.SECONDS);
        }
        paymentProcess = start("PAYMENT", PAYMENT_PORT);
        await(() -> healthy(payments));

        assertThat(paymentList(checkout.orderId()).size()).isEqualTo(1);
        assertThat(paymentList(checkout.orderId()).get(0).path("id").asText())
                .isEqualTo(paymentId.toString());
        simulate(paymentId, "SUCCESS");
        await(() -> "CONFIRMED".equals(orderStatus(checkout.orderId())));
        stock(checkout.sku(), 3, 0, 3);
    }

    @Test
    void insufficientStockReleasesEarlierLinesAndSkipsPayment() throws Exception {
        var checkout = createCheckout(Map.of("sku", UUID.randomUUID().toString(), "productName", "Missing stock",
                "quantity", 1, "unitPrice", 5));
        await(() -> "FAILED".equals(orderStatus(checkout.orderId())));
        stock(checkout.sku(), 5, 0, 5);
        assertThat(paymentList(checkout.orderId()).size()).isZero();
    }

    private Checkout createCheckout(Map<?, ?>... extraItems) {
        UUID customer = UUID.randomUUID();
        String sku = customer.toString();
        jdbc.update("INSERT INTO order_service.customers (id, email, display_name) VALUES (?, ?, 'Checkout test')",
                customer, sku + "@example.test");
        jdbc.update("INSERT INTO inventory_service.inventory (sku, warehouse_code, on_hand_quantity) VALUES (?, 'DEFAULT', 5)",
                sku);
        var lines = new ArrayList<Map<?, ?>>();
        lines.add(Map.of("sku", sku, "productName", "Example", "quantity", 2, "unitPrice", 5));
        lines.addAll(List.of(extraItems));
        var order = orders.post().uri("/api/orders").header("Idempotency-Key", sku)
                .body(Map.of("customerId", customer, "currency", "USD", "items", lines)).retrieve().body(JsonNode.class);
        assertThat(order.path("status").asText()).isEqualTo("PENDING_PAYMENT");
        return new Checkout(UUID.fromString(order.path("id").asText()), customer, sku);
    }

    private UUID pendingPayment(UUID order) throws Exception {
        await(() -> paymentList(order).size() == 1);
        var payment = paymentList(order).get(0);
        assertThat(payment.path("status").asText()).isEqualTo("PENDING");
        UUID id = UUID.fromString(payment.path("id").asText());
        await(() -> checkoutReady(order, id));
        return id;
    }

    private boolean checkoutReady(UUID order, UUID payment) {
        try {
            orders.get().uri("/api/orders/{id}/checkout-payment/{payment}", order, payment).retrieve().toBodilessEntity();
            return true;
        } catch (RestClientException exception) {
            return false;
        }
    }

    private JsonNode paymentList(UUID order) {
        return payments.get().uri("/api/orders/{id}/payments", order).retrieve().body(JsonNode.class);
    }

    private String orderStatus(UUID order) {
        return orders.get().uri("/api/orders/{id}", order).retrieve().body(JsonNode.class).path("status").asText();
    }

    private void simulate(UUID payment, String outcome) {
        payments.post().uri("/api/payments/{id}/simulate", payment).body(Map.of("outcome", outcome))
                .retrieve().toBodilessEntity();
    }

    private void stock(String sku, long onHand, long reserved, long available) {
        var result = inventory.get().uri("/api/inventory/stock?sku={sku}&warehouseCode=DEFAULT", sku)
                .retrieve().body(JsonNode.class);
        assertThat(result.path("onHandQuantity").asLong()).isEqualTo(onHand);
        assertThat(result.path("reservedQuantity").asLong()).isEqualTo(reserved);
        assertThat(result.path("availableQuantity").asLong()).isEqualTo(available);
    }

    private void publishAndWaitForCheckout(RetailEvents.Event event) throws Exception {
        try (var admin = AdminClient.create(Map.of("bootstrap.servers", broker.getBrokersAsString()))) {
            var deadLetter = new TopicPartition(event.payload().topic() + ".dlt", 0);
            long previous = endOffset(admin, deadLetter);
            var sent = kafka.send(event.payload().topic(), event.payload().aggregateId().toString(),
                    json.writeValueAsString(event)).get(10, TimeUnit.SECONDS).getRecordMetadata();
            var partition = new TopicPartition(sent.topic(), sent.partition());
            await(() -> {
                var offset = admin.listConsumerGroupOffsets("retail-checkout-v1").partitionsToOffsetAndMetadata()
                        .get(5, TimeUnit.SECONDS).get(partition);
                return offset != null && offset.offset() > sent.offset();
            });
            assertThat(endOffset(admin, deadLetter)).isEqualTo(previous);
        }
    }

    private long endOffset(AdminClient admin, TopicPartition partition) throws Exception {
        return admin.listOffsets(Map.of(partition, OffsetSpec.latest()))
                .partitionResult(partition).get(5, TimeUnit.SECONDS).offset();
    }

    private void assertStatusEvent(UUID orderId, String status) throws Exception {
        var config = KafkaTestUtils.consumerProps("checkout-status-" + orderId, "false", broker);
        try (var consumer = new DefaultKafkaConsumerFactory<>(config, new StringDeserializer(), new StringDeserializer())
                .createConsumer()) {
            consumer.subscribe(List.of(RetailEvents.ORDER_STATUS_CHANGED));
            await(() -> {
                for (var message : consumer.poll(Duration.ofMillis(250))) {
                    if (orderId.toString().equals(message.key())) {
                        assertThat(json.readTree(message.value()).path("payload").path("status").asText())
                                .isEqualTo(status);
                        return true;
                    }
                }
                return false;
            });
        }
    }

    private Process start(String service, int port) throws IOException {
        Path jar = Path.of(System.getenv("CHECKOUT_" + service + "_JAR"));
        var builder = new ProcessBuilder(Path.of(System.getProperty("java.home"), "bin", "java").toString(),
                "-jar", jar.toString()).redirectErrorStream(true).redirectOutput(logs.resolve(service + ".log").toFile());
        var environment = builder.environment();
        environment.put("SERVER_PORT", Integer.toString(port));
        environment.put("SERVER_ADDRESS", "127.0.0.1");
        environment.put("KAFKA_BOOTSTRAP_SERVERS", broker.getBrokersAsString());
        environment.put("RETAIL_EVENTS_ENABLED", "true");
        environment.put("RETAIL_EVENTS_PARTITIONS", "1");
        environment.put("RETAIL_EVENTS_POLL_MS", "100");
        environment.put("RETAIL_CHECKOUT_ENABLED", "true");
        environment.put("ORDER_SERVICE_URL", url(orderPort));
        return builder.start();
    }

    private static void await(Callable<Boolean> ready) throws Exception {
        long expires = System.nanoTime() + Duration.ofSeconds(45).toNanos();
        while (!ready.call()) {
            if (System.nanoTime() >= expires) {
                throw new AssertionError("Checkout condition was not met within 45 seconds. Service logs: " + logs);
            }
            Thread.sleep(100);
        }
    }

    private static boolean healthy(RestClient service) {
        try {
            return "UP".equals(service.get().uri("/actuator/health").retrieve().body(JsonNode.class).path("status").asText());
        } catch (RestClientException exception) {
            return false;
        }
    }

    private static int freePort() {
        try (var socket = new ServerSocket(0)) {
            return socket.getLocalPort();
        } catch (IOException exception) {
            throw new UncheckedIOException(exception);
        }
    }

    private static String url(int port) {
        return "http://127.0.0.1:" + port;
    }

    private record Checkout(UUID orderId, UUID customer, String sku) {
    }
}

package com.aniketh.retail.order;

import com.aniketh.retail.events.RetailEvents;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.context.ApplicationEventPublisher;

import java.math.BigDecimal;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class CheckoutWorkflowTest {
    @Mock OrderRepository orders;
    @Mock OrderItemRepository items;
    @Mock CheckoutClients clients;
    @Mock ApplicationEventPublisher events;

    @Test
    void paymentServiceFailureLeavesOrderPendingForKafkaRetry() {
        var fixture = fixture();
        when(clients.reserve(fixture.item.id, fixture.item.sku, "DEFAULT", 2)).thenReturn(true);
        when(clients.initiate(fixture.order.id, fixture.order.totalAmount, "USD"))
                .thenThrow(new IllegalStateException("payment unavailable"));

        assertThat(assertThrows(IllegalStateException.class, () -> fixture.workflow.start(
                new RetailEvents.OrderCreated(fixture.order.id, fixture.order.customerId,
                        fixture.order.totalAmount, "USD")))).hasMessage("payment unavailable");
        assertThat(fixture.order.status).isEqualTo(OrderStatus.PENDING_PAYMENT);
        assertThat(fixture.order.checkoutPaymentId).isNull();
        verifyNoInteractions(events);
    }

    @Test
    void inventoryFailurePreventsPaymentInitiation() {
        var fixture = fixture();
        when(clients.reserve(fixture.item.id, fixture.item.sku, "DEFAULT", 2))
                .thenThrow(new IllegalStateException("inventory unavailable"));

        assertThat(assertThrows(IllegalStateException.class, () -> fixture.workflow.start(
                new RetailEvents.OrderCreated(fixture.order.id, fixture.order.customerId,
                        fixture.order.totalAmount, "USD")))).hasMessage("inventory unavailable");
        verify(clients, never()).initiate(any(), any(), any());
        assertThat(fixture.order.status).isEqualTo(OrderStatus.PENDING_PAYMENT);
    }

    @Test
    void releaseFailurePreventsFailedTransitionAndEvent() {
        var fixture = fixture();
        UUID paymentId = UUID.randomUUID();
        fixture.order.checkoutPaymentId = paymentId;
        doThrow(new IllegalStateException("inventory unavailable"))
                .when(clients).finish(fixture.item.id, false, false);

        assertThat(assertThrows(IllegalStateException.class, () -> fixture.workflow.complete(
                new RetailEvents.PaymentCompleted(paymentId, fixture.order.id,
                        fixture.order.totalAmount, "USD", false)))).hasMessage("inventory unavailable");
        assertThat(fixture.order.status).isEqualTo(OrderStatus.PENDING_PAYMENT);
        verifyNoInteractions(events);
    }

    private Fixture fixture() {
        var order = new Order(UUID.randomUUID(), UUID.randomUUID().toString(), "USD", BigDecimal.ZERO);
        order.id = UUID.randomUUID();
        order.totalAmount = BigDecimal.TEN;
        var item = new OrderItem(order, 1, "sku", "Product", 2, BigDecimal.valueOf(5),
                BigDecimal.ZERO, BigDecimal.ZERO);
        item.id = UUID.randomUUID();
        when(orders.findForStatusUpdate(order.id)).thenReturn(Optional.of(order));
        when(items.findByOrder_IdOrderByLineNumberAsc(order.id)).thenReturn(List.of(item));
        return new Fixture(new CheckoutWorkflow(orders, items, clients, events, "DEFAULT"), order, item);
    }

    private record Fixture(CheckoutWorkflow workflow, Order order, OrderItem item) {}
}

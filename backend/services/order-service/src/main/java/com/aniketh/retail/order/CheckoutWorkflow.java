package com.aniketh.retail.order;

import com.aniketh.retail.events.InvalidRetailEventException;
import com.aniketh.retail.events.RetailEvents;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.UUID;

@Service
@ConditionalOnProperty(name = "retail.checkout.enabled", havingValue = "true")
class CheckoutWorkflow {
    private final OrderRepository orders;
    private final OrderItemRepository items;
    private final CheckoutClients clients;
    private final ApplicationEventPublisher events;
    private final String warehouse;

    CheckoutWorkflow(OrderRepository orders, OrderItemRepository items, CheckoutClients clients,
                     ApplicationEventPublisher events, @Value("${retail.checkout.warehouse:DEFAULT}") String warehouse) {
        this.orders = orders;
        this.items = items;
        this.clients = clients;
        this.events = events;
        this.warehouse = warehouse;
    }

    @Transactional
    public void start(RetailEvents.OrderCreated event) {
        Order order = lock(event.orderId());
        if (order.status != OrderStatus.PENDING_PAYMENT || order.checkoutPaymentId != null) {
            return;
        }
        if (order.totalAmount.signum() == 0) {
            transition(order, OrderStatus.FAILED);
            return;
        }

        var lines = items.findByOrder_IdOrderByLineNumberAsc(order.id);
        for (var item : lines) {
            // The immutable order-line ID is also the reservation ID, including on retries.
            if (!clients.reserve(item.id, item.sku, warehouse, item.quantity)) {
                for (var line : lines) {
                    clients.finish(line.id, false, true);
                }
                transition(order, OrderStatus.FAILED);
                return;
            }
        }
        order.checkoutPaymentId = clients.initiate(order.id, order.totalAmount, order.currency);
    }

    @Transactional
    public void complete(RetailEvents.PaymentCompleted event) {
        Order order = lock(event.orderId());
        if (!event.paymentId().equals(order.checkoutPaymentId)
                || !order.currency.equals(event.currency()) || order.totalAmount.compareTo(event.amount()) != 0) {
            throw new InvalidRetailEventException("Payment outcome does not match the order checkout.");
        }
        OrderStatus target = event.success() ? OrderStatus.CONFIRMED : OrderStatus.FAILED;
        if (order.status == target) {
            return;
        }
        if (order.status != OrderStatus.PENDING_PAYMENT) {
            throw new InvalidRetailEventException("Payment outcome conflicts with the order's final status.");
        }

        for (var item : items.findByOrder_IdOrderByLineNumberAsc(order.id)) {
            clients.finish(item.id, event.success(), false);
        }
        transition(order, target);
    }

    private Order lock(UUID id) {
        return orders.findForStatusUpdate(id).orElseThrow(() -> new InvalidRetailEventException("Order was not found."));
    }

    private void transition(Order order, OrderStatus status) {
        order.transitionTo(status);
        events.publishEvent(new RetailEvents.Event(new RetailEvents.OrderStatusChanged(order.id, status.name())));
    }
}

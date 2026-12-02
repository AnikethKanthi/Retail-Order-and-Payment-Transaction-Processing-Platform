package com.aniketh.retail.payment;

import com.aniketh.retail.events.RetailEvents;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.util.List;
import java.util.UUID;

@Service
class PaymentService {
    private final PaymentRepository payments;
    private final OrderClient orders;
    private final MockPaymentProvider provider;
    private final ApplicationEventPublisher events;
    private final PaymentRetryCache retryCache;
    @Value("${retail.checkout.enabled:false}")
    private boolean checkoutEnabled;

    PaymentService(PaymentRepository payments, OrderClient orders, MockPaymentProvider provider,
                   ApplicationEventPublisher events, PaymentRetryCache retryCache) {
        this.payments = payments;
        this.orders = orders;
        this.provider = provider;
        this.events = events;
        this.retryCache = retryCache;
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public Initiation initiate(String key, InitiatePaymentRequest request) {
        if (checkoutEnabled && !key.equals("checkout-" + request.orderId())) {
            throw conflict("Payment initiation is managed by checkout.");
        }
        var hint = retryCache.find(key);
        if (hint.isPresent()) {
            var committed = payments.findByKey(key).filter(payment -> payment.id().equals(hint.get()));
            if (committed.isPresent()) {
                return replay(committed.get(), request);
            }
        }
        payments.lockInitiation(key, request.orderId());
        var existing = payments.findByKey(key);
        if (existing.isPresent()) {
            return remember(key, replay(existing.get(), request));
        }
        if (payments.hasActiveAttempt(request.orderId())) {
            throw activeAttemptConflict();
        }

        var order = orders.get(request.orderId());
        if (!order.status().equals("PENDING_PAYMENT")) {
            throw conflict("The order is not awaiting payment.");
        }
        if (!order.currency().equals(request.currency()) || order.totalAmount().compareTo(request.amount()) != 0) {
            throw new ResponseStatusException(HttpStatus.UNPROCESSABLE_ENTITY, "Amount and currency must match the order.");
        }
        return remember(key, payments.insert(key, request)
                .map(payment -> new Initiation(payment, true))
                .orElseGet(() -> replay(payments.findByKey(key).orElseThrow(PaymentService::activeAttemptConflict),
                        request)));
    }

    private Initiation remember(String key, Initiation result) {
        events.publishEvent(new PaymentRetryCache.CommittedKey(key, result.payment().id()));
        return result;
    }

    private Initiation replay(Payment payment, InitiatePaymentRequest request) {
        if (!payment.orderId().equals(request.orderId()) || !payment.currency().equals(request.currency())
                || payment.amount().compareTo(request.amount()) != 0) {
            throw conflict("Idempotency key was already used with a different payment request.");
        }
        return new Initiation(payment, false);
    }

    public Payment get(UUID id) {
        return payments.find(id).orElseThrow(PaymentService::notFound);
    }

    public List<Payment> forOrder(UUID orderId) {
        return payments.findByOrder(orderId);
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public Payment simulate(UUID id, MockPaymentProvider.Outcome outcome) {
        Payment payment = payments.lockPayment(id).orElseThrow(PaymentService::notFound);
        if (!MockPaymentProvider.NAME.equals(payment.provider())) {
            throw conflict("Only mock payments can be simulated.");
        }
        if (payment.status().name().equals(outcome.name())) {
            return payment;
        }
        if (payment.status() != PaymentStatus.PENDING) {
            throw conflict("The payment already has a different final status.");
        }
        if (checkoutEnabled) {
            orders.requireCheckoutPayment(payment.orderId(), payment.id());
        }

        PaymentTransaction transaction = provider.complete(payment, outcome);
        payments.append(transaction);
        Payment completed = payments.complete(transaction);
        events.publishEvent(new RetailEvents.Event(new RetailEvents.PaymentCompleted(completed.id(),
                completed.orderId(), completed.amount(), completed.currency(), completed.status() == PaymentStatus.SUCCESS)));
        return completed;
    }

    private static ResponseStatusException notFound() {
        return new ResponseStatusException(HttpStatus.NOT_FOUND, "Payment was not found.");
    }

    private static ResponseStatusException conflict(String message) {
        return new ResponseStatusException(HttpStatus.CONFLICT, message);
    }

    private static ResponseStatusException activeAttemptConflict() {
        return conflict("The order already has an active or successful payment.");
    }

    record Initiation(Payment payment, boolean created) {
    }
}

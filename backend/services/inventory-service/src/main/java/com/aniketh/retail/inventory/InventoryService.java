package com.aniketh.retail.inventory;

import com.aniketh.retail.events.RetailEvents;
import org.springframework.context.ApplicationEventPublisher;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.server.ResponseStatusException;

import java.util.UUID;

@Service
@Validated
class InventoryService {
    private final InventoryRepository repository;
    private final ApplicationEventPublisher events;
    private final StockCache cache;

    InventoryService(InventoryRepository repository, ApplicationEventPublisher events, StockCache cache) {
        this.repository = repository;
        this.events = events;
        this.cache = cache;
    }

    public Stock stock(String sku, String warehouse) {
        return cache.lookup(sku.strip(), warehouse.strip(), () -> liveStock(sku, warehouse));
    }

    public Stock liveStock(String sku, String warehouse) {
        return repository.findStock(sku.strip(), warehouse.strip()).orElseThrow(
                () -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Stock was not found."));
    }

    public Reservation reservation(UUID id) {
        return repository.findReservation(id).orElseThrow(
                () -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Reservation was not found."));
    }

    @Transactional(isolation = Isolation.READ_COMMITTED, noRollbackFor = ReservationRejected.class)
    public Reservation reserve(UUID id, @NotNull @Valid ReserveRequest request) {
        repository.lockReservation(id);
        String sku = request.sku().strip();
        String warehouse = request.warehouseCode().strip();
        var existing = repository.findReservation(id);
        if (existing.isPresent()) {
            Reservation current = existing.get();
            if (!current.sku().equals(sku) || !current.warehouseCode().equals(warehouse)
                    || current.quantity() != request.quantity()) {
                throw new ResponseStatusException(HttpStatus.CONFLICT, "Reservation ID belongs to a different request.");
            }
            return current;
        }

        Stock stock = repository.findStock(sku, warehouse).orElseThrow(
                () -> rejection(id, request, "STOCK_NOT_FOUND", HttpStatus.NOT_FOUND, "Stock was not found."));
        if (!repository.reserve(stock.id(), request.quantity())) {
            throw rejection(id, request, "INSUFFICIENT_STOCK", HttpStatus.CONFLICT, "Insufficient available stock.");
        }
        var reservation = new Reservation(id, stock.id(), sku, warehouse, request.quantity(), Reservation.Status.RESERVED);
        repository.insert(reservation);
        events.publishEvent(new StockCache.StockChanged(sku, warehouse));
        events.publishEvent(new RetailEvents.Event(new RetailEvents.InventoryReserved(id, sku, warehouse, request.quantity())));
        return reservation;
    }

    private ReservationRejected rejection(UUID id, ReserveRequest request, String reason, HttpStatus status, String message) {
        events.publishEvent(new RetailEvents.Event(new RetailEvents.InventoryFailed(
                id, request.sku().strip(), request.warehouseCode().strip(), request.quantity(), reason)));
        return new ReservationRejected(status, message);
    }

    private static class ReservationRejected extends ResponseStatusException {
        ReservationRejected(HttpStatus status, String message) {
            super(status, message);
        }
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public Reservation finish(UUID id, Reservation.Status status) {
        repository.lockReservation(id);
        Reservation current = reservation(id);
        if (current.status() == status) {
            return current;
        }
        if (current.status() != Reservation.Status.RESERVED) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Reservation already has a different final status.");
        }
        if (!repository.finish(current.inventoryId(), current.quantity(), status)) {
            throw new IllegalStateException("Inventory balance is inconsistent with its reservation.");
        }
        repository.finishReservation(id, status);
        events.publishEvent(new StockCache.StockChanged(current.sku(), current.warehouseCode()));
        return new Reservation(id, current.inventoryId(), current.sku(), current.warehouseCode(), current.quantity(), status);
    }
}

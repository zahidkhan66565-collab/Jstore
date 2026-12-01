package com.jstore.database;

import com.jstore.model.Order;

import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;

/**
 * All order persistence. Every method is asynchronous: it runs on the database thread and completes the
 * returned future there, so callers must hop back to the main thread before touching the server.
 */
public interface OrderRepository {

    CompletableFuture<CreateResult> createOrder(NewOrder order, int maxPendingPerPlayer);

    CompletableFuture<Optional<Order>> find(int id);

    CompletableFuture<OrderPage> list(OrderQuery query);

    /** PENDING to APPROVED (delivery IN_PROGRESS). Succeeds for exactly one caller. */
    CompletableFuture<Transition> approve(int id, String adminName, long now);

    /** PENDING to REJECTED. */
    CompletableFuture<Transition> reject(int id, String adminName, long now);

    /** FAILED to APPROVED (delivery IN_PROGRESS), resuming after the commands already confirmed as run. */
    CompletableFuture<Transition> retryDelivery(int id, String adminName);

    CompletableFuture<Boolean> recordDeliveryProgress(int id, int commandsDone);

    CompletableFuture<Boolean> markDelivered(int id, int commandsDone, long now);

    CompletableFuture<Boolean> markDeliveryFailed(int id, int commandsDone, String error);

    CompletableFuture<ReferenceResult> setPaymentReference(int id, UUID player, String reference,
                                                           boolean rejectDuplicates);

    /** Marks orders left IN_PROGRESS by a crash or restart as FAILED so they are never delivered blindly. */
    CompletableFuture<List<Order>> recoverInterruptedDeliveries();

    CompletableFuture<Stats> stats();

    CompletableFuture<Integer> countPending();
}

package com.jstore.database;

import com.jstore.model.Order;
import com.jstore.model.Subscription;

import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;

/**
 * All order persistence. Every method is asynchronous: it runs on the database thread and completes the
 * returned future there, so callers must hop back to the main thread before touching the server.
 */
public interface OrderRepository {

    CompletableFuture<CreateResult> createOrder(NewOrder order);

    CompletableFuture<Optional<Order>> find(int id);

    CompletableFuture<OrderPage> list(OrderQuery query);

    /** PENDING to APPROVED (delivery IN_PROGRESS). Succeeds for exactly one caller. Top-ups credit the wallet. */
    CompletableFuture<Transition> approve(int id, String adminName, long now);

    /** PENDING to REJECTED (releases the coupon). */
    CompletableFuture<Transition> reject(int id, String adminName, long now, String reason);

    /** PENDING to CANCELLED, only by the buyer. */
    CompletableFuture<Transition> cancel(int id, UUID buyer, long now);

    /** APPROVED+DELIVERED (or FAILED) to REFUNDED; optionally credits the buyer's wallet. */
    CompletableFuture<Transition> refund(int id, String adminName, long now, boolean toWallet);

    /** FAILED to APPROVED (delivery IN_PROGRESS), resuming after the commands already confirmed as run. */
    CompletableFuture<Transition> retryDelivery(int id, String adminName);

    /** Marks every PENDING order older than the cutoff as EXPIRED and returns them. */
    CompletableFuture<List<Order>> expirePending(long createdBefore, long now);

    CompletableFuture<Boolean> recordDeliveryProgress(int id, int commandsDone);

    /** IN_PROGRESS to DELIVERED; when {@code durationSeconds} is above 0 also creates/extends the subscription. */
    CompletableFuture<Boolean> markDelivered(int id, int commandsDone, long now, long durationSeconds);

    CompletableFuture<Boolean> markDeliveryFailed(int id, int commandsDone, String error);

    /** IN_PROGRESS to WAITING (recipient offline and the product needs the player online). */
    CompletableFuture<Boolean> markWaiting(int id);

    /** WAITING to IN_PROGRESS for every waiting order of this recipient; returns the claimed orders. */
    CompletableFuture<List<Order>> claimWaiting(UUID recipient);

    CompletableFuture<ReferenceResult> setPaymentReference(int id, UUID player, String reference,
                                                           boolean rejectDuplicates);

    /** Marks orders left IN_PROGRESS by a crash or restart as FAILED so they are never delivered blindly. */
    CompletableFuture<List<Order>> recoverInterruptedDeliveries();

    CompletableFuture<Stats> stats();

    CompletableFuture<Integer> countPending();

    // ---- notifications for players who were offline

    CompletableFuture<Void> addNotification(UUID player, String type, int orderId);

    CompletableFuture<List<PendingNotification>> takeNotifications(UUID player);

    // ---- subscriptions (temporary products)

    /** Claims (ACTIVE to EXPIRING) every subscription that has ended. */
    CompletableFuture<List<Subscription>> claimEndedSubscriptions(long now);

    CompletableFuture<Void> finishSubscription(int id, boolean success);

    /** Claims subscriptions that end within {@code windowMillis} and were not reminded yet. */
    CompletableFuture<List<Subscription>> claimReminders(long now, long windowMillis);

    CompletableFuture<List<Subscription>> listSubscriptions(String playerName, int limit);

    CompletableFuture<Integer> recoverSubscriptions();

    // ---- loyalty

    /** Awards (once) every tier whose spend threshold the player has reached; returns the new tier names. */
    CompletableFuture<List<String>> claimLoyaltyTiers(UUID buyer, Map<String, Double> thresholds);

    // ---- maintenance

    CompletableFuture<Void> backup(Path target);
}

package com.jstore.service;

import com.jstore.JStorePlugin;
import com.jstore.config.Configs;
import com.jstore.config.Messages;
import com.jstore.config.Settings;
import com.jstore.database.CreateResult;
import com.jstore.database.NewOrder;
import com.jstore.database.Transition;
import com.jstore.model.Coupon;
import com.jstore.model.DeliveryStatus;
import com.jstore.model.Order;
import com.jstore.model.OrderKind;
import com.jstore.model.Product;
import com.jstore.payment.PaymentProvider;
import com.jstore.util.Durations;
import com.jstore.util.Ph;
import com.jstore.util.Placeholders;
import com.jstore.util.Pricing;
import com.jstore.util.Text;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;

import java.util.List;
import java.util.UUID;

/**
 * Orchestrates order actions. Methods are called on the main thread; database work is asynchronous and the
 * results are handled back on the main thread.
 */
public final class OrderService {
    public enum PayMethod { MANUAL, WALLET }

    private static final Runnable NOTHING = () -> { };

    private final JStorePlugin plugin;

    public OrderService(JStorePlugin plugin) {
        this.plugin = plugin;
    }

    // ------------------------------------------------------------------ creating orders

    /**
     * Creates an order. The price always comes from the catalog (never from the player). A gift has a recipient
     * different from the buyer. The coupon the buyer armed with /storecoupon is applied by the database.
     */
    public void createOrder(Player buyer, String categoryId, String productId, UUID recipientUuid,
                            String recipientName, PayMethod method) {
        Configs cfg = plugin.configs();
        Messages messages = cfg.messages();
        Settings settings = cfg.settings();
        Product product = cfg.catalog().find(categoryId, productId);
        if (product == null || !product.enabled()) {
            messages.send(buyer, "invalid-product");
            return;
        }
        boolean gift = !recipientUuid.equals(buyer.getUniqueId());
        if (gift && (!settings.giftsEnabled() || !product.giftable() || !buyer.hasPermission("jstore.gift"))) {
            messages.send(buyer, "gift-not-allowed");
            return;
        }
        PaymentProvider provider = plugin.payments().defaultProvider();
        if (method == PayMethod.WALLET && !settings.walletEnabled()) {
            messages.send(buyer, "wallet-disabled");
            return;
        }
        if (method == PayMethod.MANUAL && provider == null) {
            messages.send(buyer, "payments-disabled");
            return;
        }
        Coupon coupon = settings.couponsEnabled() ? plugin.couponService().active(buyer.getUniqueId()) : null;
        NewOrder request = new NewOrder(buyer.getUniqueId(), buyer.getName(), recipientUuid, recipientName,
                OrderKind.PURCHASE, product.id(), product.categoryId(), Text.strip(product.name()),
                product.effectivePrice(), System.currentTimeMillis(),
                method == PayMethod.WALLET ? "wallet" : "manual",
                coupon == null ? null : coupon.code(),
                product.stock(), product.limitPerPlayer(), product.cooldownSeconds(),
                settings.maxPendingPerPlayer());
        plugin.repository().createOrder(request)
                .whenComplete((result, error) -> plugin.sync(() -> onCreated(buyer, provider, result, error)));
    }

    /** Creates a wallet top-up order that an administrator approves after checking the payment. */
    public void createTopup(Player buyer, double amount) {
        Configs cfg = plugin.configs();
        Messages messages = cfg.messages();
        Settings settings = cfg.settings();
        if (!settings.walletEnabled()) {
            messages.send(buyer, "wallet-disabled");
            return;
        }
        PaymentProvider provider = plugin.payments().defaultProvider();
        if (provider == null) {
            messages.send(buyer, "payments-disabled");
            return;
        }
        double value = Pricing.round2(amount);
        if (!(value >= settings.minTopup()) || value > settings.maxTopup()) {
            messages.send(buyer, "wallet-topup-range", new Ph().put("min", settings.money(settings.minTopup()))
                    .put("max", settings.money(settings.maxTopup())));
            return;
        }
        NewOrder request = new NewOrder(buyer.getUniqueId(), buyer.getName(), buyer.getUniqueId(), buyer.getName(),
                OrderKind.TOPUP, "topup", "wallet", "Wallet top-up", value, System.currentTimeMillis(), "manual",
                null, -1, 0, 0, settings.maxPendingPerPlayer());
        plugin.repository().createOrder(request)
                .whenComplete((result, error) -> plugin.sync(() -> onCreated(buyer, provider, result, error)));
    }

    private void onCreated(Player buyer, PaymentProvider provider, CreateResult result, Throwable error) {
        Configs cfg = plugin.configs();
        Messages messages = cfg.messages();
        if (error != null) {
            plugin.databaseError(buyer, error);
            return;
        }
        switch (result.outcome()) {
            case PENDING_LIMIT -> messages.send(buyer, "order-limit-reached",
                    new Ph().put("max", cfg.settings().maxPendingPerPlayer()));
            case OUT_OF_STOCK -> messages.send(buyer, "product-out-of-stock");
            case PLAYER_LIMIT -> messages.send(buyer, "product-player-limit");
            case COOLDOWN -> messages.send(buyer, "product-cooldown",
                    new Ph().put("time", Durations.format(result.number())));
            case COUPON_INVALID -> {
                plugin.couponService().clear(buyer.getUniqueId());
                messages.send(buyer, "coupon-" + result.detail());
                messages.send(buyer, "coupon-removed");
            }
            case INSUFFICIENT_FUNDS -> messages.send(buyer, "wallet-insufficient",
                    new Ph().put("balance", plugin.walletService().format(result.number())));
            case CREATED -> orderCreated(buyer, provider, result.order());
        }
    }

    private void orderCreated(Player buyer, PaymentProvider provider, Order order) {
        Configs cfg = plugin.configs();
        Messages messages = cfg.messages();
        Ph ph = Placeholders.order(order, cfg.settings());
        if (order.couponCode() != null) {
            plugin.couponService().clear(order.playerUuid());
        }
        plugin.getLogger().info("[Order] #" + order.id() + " created by " + order.playerName() + " for "
                + order.categoryId() + "/" + order.productId() + " -> " + order.recipientName() + " ("
                + order.price() + ", " + order.paymentMethod() + ")");

        if (order.status() == com.jstore.model.OrderStatus.APPROVED) {
            // Paid with the wallet (or free): approved at once, deliver now.
            plugin.walletService().refresh(order.playerUuid());
            if (buyer.isOnline()) {
                messages.send(buyer, order.paidWithWallet() ? "order-paid-wallet" : "order-free", ph);
            }
            plugin.delivery().deliver(order, Actors.of(plugin, buyer), NOTHING);
            return;
        }

        if (buyer.isOnline()) {
            messages.send(buyer, order.kind() == OrderKind.TOPUP ? "topup-created" : "order-created", ph);
            messages.send(buyer, "order-pending", ph);
            for (String line : provider.instructions(order)) {
                buyer.sendMessage(line);
            }
            if (cfg.settings().qrAutoGive()) {
                plugin.qr().give(buyer, order);
            }
        }
        if (cfg.settings().notifyNewOrder()) {
            plugin.broadcast("jstore.approve", "admin-new-order", ph);
        }
        plugin.integrations().newOrder(order);
    }

    // ------------------------------------------------------------------ staff actions

    public void approve(Actor actor, int id, Runnable after) {
        plugin.repository().approve(id, actor.name(), System.currentTimeMillis())
                .whenComplete((transition, error) -> plugin.sync(() -> {
                    if (!checkTransition(actor, transition, error, after)) {
                        return;
                    }
                    Order order = transition.order();
                    Configs cfg = plugin.configs();
                    Ph ph = Placeholders.order(order, cfg.settings());
                    plugin.getLogger().info("[Order] #" + order.id() + " approved by " + actor.name());
                    if (order.kind() == OrderKind.TOPUP) {
                        long cents = transition.balanceCents() == null ? 0 : transition.balanceCents();
                        actor.send("topup-approved", ph.put("balance", plugin.walletService().format(cents)));
                        plugin.walletService().refresh(order.recipientUuid());
                        plugin.notifier().notify(order.playerUuid(), "wallet-credited", order);
                        after.run();
                        return;
                    }
                    actor.send("order-approved", ph);
                    plugin.notifier().notify(order.playerUuid(), "approved", order);
                    plugin.integrations().approved(order);
                    plugin.delivery().deliver(order, actor, after);
                }));
    }

    public void reject(Actor actor, int id, String reason, Runnable after) {
        String why = reason == null || reason.isBlank() ? null : Text.truncate(reason.trim(), 200);
        plugin.repository().reject(id, actor.name(), System.currentTimeMillis(), why)
                .whenComplete((transition, error) -> plugin.sync(() -> {
                    if (!checkTransition(actor, transition, error, after)) {
                        return;
                    }
                    Order order = transition.order();
                    plugin.getLogger().info("[Order] #" + order.id() + " rejected by " + actor.name());
                    actor.send("order-rejected", Placeholders.order(order, plugin.configs().settings()));
                    plugin.notifier().notify(order.playerUuid(), "rejected", order);
                    after.run();
                }));
    }

    /** Re-runs the delivery of a FAILED order, continuing after the commands that already succeeded. */
    public void retry(Actor actor, int id, Runnable after) {
        plugin.repository().retryDelivery(id, actor.name())
                .whenComplete((transition, error) -> plugin.sync(() -> {
                    if (!checkTransition(actor, transition, error, after)) {
                        return;
                    }
                    Order order = transition.order();
                    plugin.getLogger().info("[Order] #" + order.id() + " delivery retried by " + actor.name()
                            + " (resuming after " + order.commandsDone() + " command(s))");
                    actor.send("order-retrying", Placeholders.order(order, plugin.configs().settings()));
                    plugin.delivery().deliver(order, actor, after);
                }));
    }

    /** Marks a delivered (or failed) order as refunded and runs the product's refund commands. */
    public void refund(Actor actor, int id, boolean toWallet, Runnable after) {
        plugin.repository().refund(id, actor.name(), System.currentTimeMillis(), toWallet)
                .whenComplete((transition, error) -> plugin.sync(() -> {
                    if (!checkTransition(actor, transition, error, after)) {
                        return;
                    }
                    Order order = transition.order();
                    Configs cfg = plugin.configs();
                    Ph ph = Placeholders.order(order, cfg.settings());
                    plugin.getLogger().info("[Order] #" + order.id() + " refunded by " + actor.name()
                            + (transition.balanceCents() != null ? " (credited to the wallet)" : ""));
                    actor.send("order-refunded", ph);
                    if (transition.balanceCents() != null) {
                        actor.send("refund-wallet-credited", ph);
                        plugin.walletService().refresh(order.playerUuid());
                    }
                    plugin.notifier().notify(order.playerUuid(), "refunded", order);
                    if (transition.beforeDelivery() == DeliveryStatus.DELIVERED) {
                        plugin.delivery().runRefundCommands(order, actor);
                    }
                    after.run();
                }));
    }

    /** A player cancels their own pending order. */
    public void cancel(Player player, int id, Runnable after) {
        plugin.repository().cancel(id, player.getUniqueId(), System.currentTimeMillis())
                .whenComplete((transition, error) -> plugin.sync(() -> {
                    Actor actor = Actors.of(plugin, player);
                    if (!checkTransition(actor, transition, error, after)) {
                        return;
                    }
                    Order order = transition.order();
                    plugin.getLogger().info("[Order] #" + order.id() + " cancelled by " + player.getName());
                    actor.send("order-cancelled", Placeholders.order(order, plugin.configs().settings()));
                    after.run();
                }));
    }

    /** Expires old pending orders. Called by the periodic sweep. */
    public void expireOld() {
        int minutes = plugin.configs().settings().orderExpireMinutes();
        if (minutes <= 0) {
            return;
        }
        long now = System.currentTimeMillis();
        plugin.repository().expirePending(now - minutes * 60_000L, now)
                .whenComplete((orders, error) -> plugin.sync(() -> {
                    if (error != null || orders == null) {
                        return;
                    }
                    for (Order order : orders) {
                        plugin.getLogger().info("[Order] #" + order.id() + " expired (not approved in time)");
                        plugin.notifier().notify(order.playerUuid(), "expired", order);
                    }
                }));
    }

    /** Shared handling of NOT_FOUND / WRONG_STATE / database errors. @return true if the transition succeeded */
    private boolean checkTransition(Actor actor, Transition transition, Throwable error, Runnable after) {
        Configs cfg = plugin.configs();
        if (error != null) {
            plugin.databaseError(actor, error);
            after.run();
            return false;
        }
        switch (transition.outcome()) {
            case NOT_FOUND -> {
                actor.send("order-not-found");
                after.run();
                return false;
            }
            case WRONG_STATE -> {
                actor.send("order-wrong-state", Placeholders.order(transition.order(), cfg.settings()));
                after.run();
                return false;
            }
            default -> {
                return true;
            }
        }
    }

    // ------------------------------------------------------------------ payment reference

    public void setReference(Player player, int id, String rawReference) {
        Configs cfg = plugin.configs();
        Messages messages = cfg.messages();
        String reference = Text.sanitizeReference(rawReference, cfg.settings().referencePattern());
        if (reference == null) {
            messages.send(player, "payment-reference-invalid");
            return;
        }
        plugin.repository().setPaymentReference(id, player.getUniqueId(), reference,
                        cfg.settings().rejectDuplicateReferences())
                .whenComplete((result, error) -> plugin.sync(() -> {
                    Messages current = plugin.configs().messages();
                    if (error != null) {
                        plugin.databaseError(player, error);
                        return;
                    }
                    Ph ph = new Ph().put("id", id).put("reference", reference);
                    switch (result) {
                        case SAVED -> {
                            plugin.getLogger().info("[Order] #" + id + " payment reference set by "
                                    + player.getName());
                            current.send(player, "payment-reference-saved", ph);
                            plugin.repository().find(id).thenAccept(order -> order.ifPresent(o ->
                                    plugin.sync(() -> plugin.integrations().referenceSet(o))));
                        }
                        case NOT_FOUND -> current.send(player, "order-not-found", ph);
                        case NOT_PENDING -> current.send(player, "order-not-pending", ph);
                        case DUPLICATE -> current.send(player, "payment-reference-duplicate", ph);
                    }
                }));
    }

    /** Orders where the recipient is waiting to join: called when a player joins. */
    public void deliverWaiting(Player player) {
        plugin.repository().claimWaiting(player.getUniqueId())
                .whenComplete((orders, error) -> plugin.sync(() -> {
                    if (error != null || orders == null || !player.isOnline()) {
                        if (error != null) {
                            plugin.getLogger().warning("Could not check waiting deliveries: " + error.getMessage());
                        }
                        return;
                    }
                    List<Order> list = orders;
                    for (Order order : list) {
                        plugin.getLogger().info("[Delivery] order #" + order.id() + ": " + order.recipientName()
                                + " joined, delivering now");
                        plugin.delivery().deliver(order, Actors.console(plugin), NOTHING);
                    }
                }));
    }

    /** Convenience for menus that only have the order owner. */
    public static boolean isOwner(Order order, Player player) {
        return order.playerUuid().equals(player.getUniqueId());
    }

    static boolean online(UUID uuid) {
        return Bukkit.getPlayer(uuid) != null;
    }
}

package com.jstore.service;

import com.jstore.JStorePlugin;
import com.jstore.config.Configs;
import com.jstore.config.Messages;
import com.jstore.database.CreateResult;
import com.jstore.database.NewOrder;
import com.jstore.database.Transition;
import com.jstore.model.Order;
import com.jstore.model.Product;
import com.jstore.payment.PaymentProvider;
import com.jstore.util.Ph;
import com.jstore.util.Placeholders;
import com.jstore.util.Text;
import org.bukkit.Bukkit;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;

/**
 * Orchestrates order actions. Methods are called on the main thread; database work is asynchronous and the
 * results are handled back on the main thread.
 */
public final class OrderService {
    private final JStorePlugin plugin;

    public OrderService(JStorePlugin plugin) {
        this.plugin = plugin;
    }

    /** Creates a PENDING order. The price always comes from products.yml, never from the player. */
    public void createOrder(Player player, String categoryId, String productId) {
        Configs cfg = plugin.configs();
        Messages messages = cfg.messages();
        Product product = cfg.catalog().find(categoryId, productId);
        if (product == null || !product.enabled()) {
            messages.send(player, "invalid-product");
            return;
        }
        PaymentProvider provider = plugin.payments().defaultProvider();
        if (provider == null) {
            messages.send(player, "payments-disabled");
            return;
        }
        NewOrder request = new NewOrder(player.getUniqueId(), player.getName(), product.id(), product.categoryId(),
                Text.strip(product.name()), product.price(), System.currentTimeMillis(), provider.id());

        plugin.repository().createOrder(request, cfg.settings().maxPendingPerPlayer())
                .whenComplete((result, error) -> plugin.sync(() -> onCreated(player, provider, result, error)));
    }

    private void onCreated(Player player, PaymentProvider provider, CreateResult result, Throwable error) {
        Configs cfg = plugin.configs();
        Messages messages = cfg.messages();
        if (error != null) {
            plugin.databaseError(player, error);
            return;
        }
        if (result.limitReached()) {
            messages.send(player, "order-limit-reached", new Ph().put("max", cfg.settings().maxPendingPerPlayer()));
            return;
        }
        Order order = result.order();
        Ph ph = Placeholders.order(order, cfg.settings());
        plugin.getLogger().info("[Order] #" + order.id() + " created by " + order.playerName() + " for "
                + order.categoryId() + "/" + order.productId() + " (" + order.price() + ")");
        if (player.isOnline()) {
            messages.send(player, "order-created", ph);
            messages.send(player, "order-pending", ph);
            for (String line : provider.instructions(order)) {
                player.sendMessage(line);
            }
        }
        if (cfg.settings().notifyNewOrder()) {
            plugin.broadcast("jstore.approve", "admin-new-order", ph);
        }
    }

    public void approve(CommandSender admin, int id, Runnable after) {
        plugin.repository().approve(id, admin.getName(), System.currentTimeMillis())
                .whenComplete((transition, error) -> plugin.sync(() -> {
                    if (!checkTransition(admin, transition, error, after)) {
                        return;
                    }
                    Order order = transition.order();
                    Configs cfg = plugin.configs();
                    Ph ph = Placeholders.order(order, cfg.settings());
                    plugin.getLogger().info("[Order] #" + order.id() + " approved by " + admin.getName());
                    cfg.messages().send(admin, "order-approved", ph);
                    Player player = Bukkit.getPlayer(order.playerUuid());
                    if (player != null) {
                        cfg.messages().send(player, "order-approved-player", ph);
                    }
                    plugin.delivery().deliver(order, admin, after);
                }));
    }

    public void reject(CommandSender admin, int id, Runnable after) {
        plugin.repository().reject(id, admin.getName(), System.currentTimeMillis())
                .whenComplete((transition, error) -> plugin.sync(() -> {
                    if (!checkTransition(admin, transition, error, after)) {
                        return;
                    }
                    Order order = transition.order();
                    Configs cfg = plugin.configs();
                    Ph ph = Placeholders.order(order, cfg.settings());
                    plugin.getLogger().info("[Order] #" + order.id() + " rejected by " + admin.getName());
                    cfg.messages().send(admin, "order-rejected", ph);
                    Player player = Bukkit.getPlayer(order.playerUuid());
                    if (player != null) {
                        cfg.messages().send(player, "order-rejected-player", ph);
                    }
                    after.run();
                }));
    }

    /** Re-runs the delivery of a FAILED order, continuing after the commands that already succeeded. */
    public void retry(CommandSender admin, int id, Runnable after) {
        plugin.repository().retryDelivery(id, admin.getName())
                .whenComplete((transition, error) -> plugin.sync(() -> {
                    if (!checkTransition(admin, transition, error, after)) {
                        return;
                    }
                    Order order = transition.order();
                    Configs cfg = plugin.configs();
                    plugin.getLogger().info("[Order] #" + order.id() + " delivery retried by " + admin.getName()
                            + " (resuming after " + order.commandsDone() + " command(s))");
                    cfg.messages().send(admin, "order-retrying", Placeholders.order(order, cfg.settings()));
                    plugin.delivery().deliver(order, admin, after);
                }));
    }

    /** Shared handling of NOT_FOUND / WRONG_STATE / database errors. @return true if the transition succeeded */
    private boolean checkTransition(CommandSender admin, Transition transition, Throwable error, Runnable after) {
        Configs cfg = plugin.configs();
        Messages messages = cfg.messages();
        if (error != null) {
            plugin.databaseError(admin, error);
            after.run();
            return false;
        }
        switch (transition.outcome()) {
            case NOT_FOUND -> {
                messages.send(admin, "order-not-found");
                after.run();
                return false;
            }
            case WRONG_STATE -> {
                messages.send(admin, "order-wrong-state",
                        Placeholders.order(transition.order(), cfg.settings()));
                after.run();
                return false;
            }
            default -> {
                return true;
            }
        }
    }

    public void setReference(Player player, int id, String rawReference) {
        Configs cfg = plugin.configs();
        Messages messages = cfg.messages();
        String reference = Text.sanitizeReference(rawReference);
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
                        }
                        case NOT_FOUND -> current.send(player, "order-not-found", ph);
                        case NOT_PENDING -> current.send(player, "order-not-pending", ph);
                        case DUPLICATE -> current.send(player, "payment-reference-duplicate", ph);
                    }
                }));
    }
}

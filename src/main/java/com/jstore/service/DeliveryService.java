package com.jstore.service;

import com.jstore.JStorePlugin;
import com.jstore.config.Configs;
import com.jstore.config.Messages;
import com.jstore.config.Settings;
import com.jstore.model.Order;
import com.jstore.model.Product;
import com.jstore.model.Subscription;
import com.jstore.util.Durations;
import com.jstore.util.Money;
import com.jstore.util.Ph;
import com.jstore.util.Placeholders;
import com.jstore.util.Text;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.logging.Level;
import java.util.regex.Pattern;

/**
 * Runs the delivery commands of an order that has ALREADY been atomically moved to APPROVED / IN_PROGRESS by the
 * database. Because only one caller can win that transition, an order is never delivered twice. Each command that
 * ran successfully is recorded, so a retry resumes after it instead of repeating it.
 */
public final class DeliveryService {
    private static final Pattern SAFE_NAME = Pattern.compile("[A-Za-z0-9_.\\-]{1,32}");

    private final JStorePlugin plugin;

    public DeliveryService(JStorePlugin plugin) {
        this.plugin = plugin;
    }

    /** Main thread only. {@code after} always runs on the main thread when the delivery attempt is finished. */
    public void deliver(Order order, Actor actor, Runnable after) {
        Configs cfg = plugin.configs();
        Product product = cfg.catalog().find(order.categoryId(), order.productId());
        if (product == null) {
            fail(order, order.commandsDone(), "Product '" + order.categoryId() + "/" + order.productId()
                    + "' no longer exists in plugins/JStore/category/", actor, after);
            return;
        }
        List<String> commands = product.deliveryCommands();
        if (commands.isEmpty()) {
            fail(order, order.commandsDone(), "The product has no delivery-commands configured", actor, after);
            return;
        }
        if (!SAFE_NAME.matcher(order.recipientName()).matches() || !SAFE_NAME.matcher(order.playerName()).matches()) {
            fail(order, order.commandsDone(), "A player name contains characters that are not allowed in commands",
                    actor, after);
            return;
        }
        if (product.requireOnline() && Bukkit.getPlayer(order.recipientUuid()) == null) {
            plugin.repository().markWaiting(order.id()).whenComplete((ok, error) -> plugin.sync(() -> {
                Ph ph = Placeholders.order(order, plugin.configs().settings());
                if (error != null || !Boolean.TRUE.equals(ok)) {
                    plugin.getLogger().severe("[Delivery] order #" + order.id() + ": could not mark it as waiting; "
                            + "use /storeadmin retry " + order.id() + " later.");
                }
                plugin.getLogger().info("[Delivery] order #" + order.id() + " waits until " + order.recipientName()
                        + " joins");
                actor.send("delivery-waiting", ph);
                after.run();
            }));
            return;
        }

        int start = Math.min(order.commandsDone(), commands.size());
        for (int i = start; i < commands.size(); i++) {
            String command = expand(commands.get(i), order, product);
            if (command.isEmpty() || command.indexOf('\n') >= 0 || command.indexOf('\r') >= 0) {
                fail(order, i, "Command " + (i + 1) + "/" + commands.size() + " is empty or contains a line break",
                        actor, after);
                return;
            }
            plugin.getLogger().info("[Delivery] order #" + order.id() + " running command " + (i + 1) + "/"
                    + commands.size() + ": " + command);
            String error = run(command);
            if (error != null) {
                fail(order, i, "Command " + (i + 1) + "/" + commands.size() + " failed: " + error, actor, after);
                return;
            }
            plugin.getLogger().info("[Delivery] order #" + order.id() + " command " + (i + 1) + "/"
                    + commands.size() + " succeeded");
            recordProgress(order.id(), i + 1);
        }
        complete(order, product, commands.size(), actor, after);
    }

    private String expand(String template, Order order, Product product) {
        String command = template
                .replace("%player%", order.recipientName())
                .replace("%buyer%", order.playerName())
                .replace("%uuid%", order.recipientUuid().toString())
                .replace("%order_id%", Integer.toString(order.id()))
                .replace("%product%", Text.strip(product.name()))
                .replace("%category%", order.categoryId())
                .replace("%price%", Money.plain(order.price()))
                .replace("%duration%", Durations.format(product.durationSeconds()).replace(" ", ""))
                .trim();
        while (command.startsWith("/")) {
            command = command.substring(1).trim();
        }
        return command;
    }

    /** @return null on success, otherwise a description of the failure */
    private String run(String command) {
        try {
            boolean ok = Bukkit.dispatchCommand(Bukkit.getConsoleSender(), command);
            return ok ? null : "'" + command + "' was not accepted (unknown command, wrong usage, or the "
                    + "plugin reported failure)";
        } catch (Exception e) {
            plugin.getLogger().log(Level.SEVERE, "[Delivery] exception while running '" + command + "'", e);
            return "'" + command + "' threw " + e;
        }
    }

    private void recordProgress(int orderId, int done) {
        plugin.repository().recordDeliveryProgress(orderId, done).whenComplete((ok, error) -> {
            if (error != null || !Boolean.TRUE.equals(ok)) {
                plugin.getLogger().warning("[Delivery] could not record progress (" + done + " commands) of order #"
                        + orderId + "; a retry might repeat command " + done + ".");
            }
        });
    }

    private void complete(Order order, Product product, int total, Actor actor, Runnable after) {
        plugin.repository().markDelivered(order.id(), total, System.currentTimeMillis(), product.durationSeconds())
                .whenComplete((ok, error) -> plugin.sync(() -> {
                    Configs cfg = plugin.configs();
                    Ph ph = Placeholders.order(order, cfg.settings());
                    if (error != null || !Boolean.TRUE.equals(ok)) {
                        plugin.getLogger().severe("[Delivery] order #" + order.id() + ": all commands ran but the "
                                + "database could not record DELIVERED. Do NOT retry blindly; check the player.");
                        plugin.broadcast("jstore.approve", "delivery-record-failed", ph);
                        after.run();
                        return;
                    }
                    plugin.getLogger().info("[Delivery] order #" + order.id() + " delivered to "
                            + order.recipientName() + " (" + total + " command(s))");
                    if (actor != null) {
                        actor.send("delivery-success", ph);
                    }
                    if (order.isGift()) {
                        plugin.notifier().notify(order.playerUuid(), "gift-delivered", order);
                        plugin.notifier().notify(order.recipientUuid(), "gift-received", order);
                    } else {
                        plugin.notifier().notify(order.playerUuid(), "delivered", order);
                    }
                    if (product.isTemporary()) {
                        plugin.getLogger().info("[Subscription] order #" + order.id() + " is temporary ("
                                + Durations.format(product.durationSeconds()) + ")");
                    }
                    checkLoyalty(order);
                    after.run();
                }));
    }

    private void fail(Order order, int done, String error, Actor actor, Runnable after) {
        plugin.getLogger().severe("[Delivery] order #" + order.id() + " (" + order.recipientName() + ", "
                + order.categoryId() + "/" + order.productId() + ") FAILED: " + error);
        plugin.repository().markDeliveryFailed(order.id(), done, Text.truncate(error, 500))
                .whenComplete((ok, dbError) -> plugin.sync(() -> {
                    Configs cfg = plugin.configs();
                    Ph ph = Placeholders.order(order, cfg.settings()).put("error", error).put("done", done);
                    if (dbError != null || !Boolean.TRUE.equals(ok)) {
                        plugin.getLogger().severe("[Delivery] could not store the FAILED state of order #"
                                + order.id() + "; it will be marked FAILED on the next restart.");
                    }
                    plugin.broadcast("jstore.approve", "delivery-failed", ph);
                    if (actor != null && !actor.seesBroadcasts()) {
                        actor.send("delivery-failed", ph);
                    }
                    plugin.notifier().notify(order.playerUuid(), "delivery-failed", order);
                    plugin.integrations().deliveryFailed(order, error);
                    after.run();
                }));
    }

    // ------------------------------------------------------------------ refunds

    /** Runs the product's refund-commands (for example removing a rank) after an order was refunded. */
    public void runRefundCommands(Order order, Actor actor) {
        Product product = plugin.configs().catalog().find(order.categoryId(), order.productId());
        Ph ph = Placeholders.order(order, plugin.configs().settings());
        if (product == null || product.refundCommands().isEmpty()) {
            actor.send("refund-no-commands", ph);
            return;
        }
        if (!SAFE_NAME.matcher(order.recipientName()).matches()) {
            actor.send("refund-command-failed", ph.put("error", "unsafe player name"));
            return;
        }
        int failures = 0;
        for (String template : product.refundCommands()) {
            String command = expand(template, order, product);
            plugin.getLogger().info("[Refund] order #" + order.id() + " running: " + command);
            String error = run(command);
            if (error != null) {
                failures++;
                plugin.getLogger().severe("[Refund] order #" + order.id() + " failed: " + error);
                actor.send("refund-command-failed", ph.put("error", error));
            }
        }
        if (failures == 0) {
            actor.send("refund-commands-done", ph);
        }
    }

    // ------------------------------------------------------------------ subscriptions and loyalty

    /** Runs the expire-commands of a temporary product whose time is up. */
    public void expireSubscription(Subscription sub) {
        Product product = plugin.configs().catalog().find(sub.categoryId(), sub.productId());
        boolean ok = true;
        String problem = null;
        if (!SAFE_NAME.matcher(sub.recipientName()).matches()) {
            ok = false;
            problem = "unsafe player name";
        } else if (product == null) {
            ok = false;
            problem = "the product no longer exists";
        } else {
            for (String template : product.expireCommands()) {
                String command = template
                        .replace("%player%", sub.recipientName())
                        .replace("%uuid%", sub.recipientUuid().toString())
                        .replace("%order_id%", Integer.toString(sub.orderId()))
                        .replace("%product%", Text.strip(product.name()))
                        .replace("%category%", sub.categoryId())
                        .trim();
                while (command.startsWith("/")) {
                    command = command.substring(1).trim();
                }
                plugin.getLogger().info("[Subscription] #" + sub.id() + " running expire command: " + command);
                String error = run(command);
                if (error != null) {
                    ok = false;
                    problem = error;
                    break;
                }
            }
        }
        boolean success = ok;
        if (!success) {
            plugin.getLogger().severe("[Subscription] #" + sub.id() + " (" + sub.recipientName() + ", "
                    + sub.productName() + ") could not be removed: " + problem + ". Remove it manually.");
            plugin.broadcast("jstore.approve", "subscription-failed", new Ph().put("player", sub.recipientName())
                    .put("product", sub.productName()).put("error", String.valueOf(problem)));
        } else {
            plugin.getLogger().info("[Subscription] #" + sub.id() + " ended for " + sub.recipientName());
        }
        plugin.repository().finishSubscription(sub.id(), success).whenComplete((ignored, error) -> {
            if (error != null) {
                plugin.getLogger().log(Level.WARNING, "Could not store the end of subscription #" + sub.id(), error);
            }
        });
        if (success) {
            plugin.repository().find(sub.orderId()).thenAccept(order -> order.ifPresent(o ->
                    plugin.sync(() -> plugin.notifier().notify(sub.recipientUuid(), "subscription-ended", o))));
        }
    }

    /** Awards loyalty tiers (once) after a delivered purchase. */
    private void checkLoyalty(Order order) {
        Settings settings = plugin.configs().settings();
        if (!settings.loyaltyEnabled() || settings.loyaltyTiers().isEmpty()
                || order.kind() != com.jstore.model.OrderKind.PURCHASE) {
            return;
        }
        Map<String, Double> thresholds = new LinkedHashMap<>();
        for (Settings.LoyaltyTier tier : settings.loyaltyTiers()) {
            thresholds.put(tier.name(), tier.spent());
        }
        plugin.repository().claimLoyaltyTiers(order.playerUuid(), thresholds)
                .whenComplete((names, error) -> plugin.sync(() -> {
                    if (error != null || names == null) {
                        return;
                    }
                    Messages messages = plugin.configs().messages();
                    for (String name : names) {
                        Settings.LoyaltyTier tier = settings.loyaltyTiers().stream()
                                .filter(t -> t.name().equals(name)).findFirst().orElse(null);
                        if (tier == null || !SAFE_NAME.matcher(order.playerName()).matches()) {
                            continue;
                        }
                        plugin.getLogger().info("[Loyalty] " + order.playerName() + " reached tier " + name);
                        for (String template : tier.commands()) {
                            String command = template.replace("%player%", order.playerName())
                                    .replace("%uuid%", order.playerUuid().toString())
                                    .replace("%tier%", name).trim();
                            while (command.startsWith("/")) {
                                command = command.substring(1).trim();
                            }
                            String problem = run(command);
                            if (problem != null) {
                                plugin.getLogger().severe("[Loyalty] tier " + name + " command failed: " + problem);
                            }
                        }
                        Player player = Bukkit.getPlayer(order.playerUuid());
                        if (player != null) {
                            messages.send(player, "loyalty-unlocked", new Ph().put("tier", name));
                        }
                    }
                }));
    }
}

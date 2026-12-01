package com.jstore.service;

import com.jstore.JStorePlugin;
import com.jstore.config.Configs;
import com.jstore.config.Messages;
import com.jstore.model.Order;
import com.jstore.model.Product;
import com.jstore.util.Money;
import com.jstore.util.Ph;
import com.jstore.util.Placeholders;
import com.jstore.util.Text;
import org.bukkit.Bukkit;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;

import java.util.List;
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
    public void deliver(Order order, CommandSender actor, Runnable after) {
        Configs cfg = plugin.configs();
        Product product = cfg.catalog().find(order.categoryId(), order.productId());
        if (product == null) {
            fail(order, order.commandsDone(), "Product '" + order.categoryId() + "/" + order.productId()
                    + "' no longer exists in products.yml", actor, after);
            return;
        }
        List<String> commands = product.deliveryCommands();
        if (commands.isEmpty()) {
            fail(order, order.commandsDone(), "The product has no delivery-commands configured", actor, after);
            return;
        }
        if (!SAFE_NAME.matcher(order.playerName()).matches()) {
            fail(order, order.commandsDone(), "The player name '" + order.playerName()
                    + "' contains characters that are not allowed in commands", actor, after);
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
        complete(order, commands.size(), actor, after);
    }

    private String expand(String template, Order order, Product product) {
        String command = template
                .replace("%player%", order.playerName())
                .replace("%uuid%", order.playerUuid().toString())
                .replace("%order_id%", Integer.toString(order.id()))
                .replace("%product%", Text.strip(product.name()))
                .replace("%category%", order.categoryId())
                .replace("%price%", Money.plain(order.price()))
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

    private void complete(Order order, int total, CommandSender actor, Runnable after) {
        plugin.repository().markDelivered(order.id(), total, System.currentTimeMillis())
                .whenComplete((ok, error) -> plugin.sync(() -> {
                    Configs cfg = plugin.configs();
                    Messages messages = cfg.messages();
                    Ph ph = Placeholders.order(order, cfg.settings());
                    if (error != null || !Boolean.TRUE.equals(ok)) {
                        plugin.getLogger().severe("[Delivery] order #" + order.id() + ": all commands ran but the "
                                + "database could not record DELIVERED. Do NOT retry blindly; check the player.");
                        plugin.broadcast("jstore.approve", "delivery-record-failed", ph);
                        after.run();
                        return;
                    }
                    plugin.getLogger().info("[Delivery] order #" + order.id() + " delivered to "
                            + order.playerName() + " (" + total + " command(s))");
                    if (actor != null) {
                        messages.send(actor, "delivery-success", ph);
                    }
                    Player player = Bukkit.getPlayer(order.playerUuid());
                    if (player != null) {
                        messages.send(player, "delivery-success-player", ph);
                    }
                    after.run();
                }));
    }

    private void fail(Order order, int done, String error, CommandSender actor, Runnable after) {
        plugin.getLogger().severe("[Delivery] order #" + order.id() + " (" + order.playerName() + ", "
                + order.categoryId() + "/" + order.productId() + ") FAILED: " + error);
        plugin.repository().markDeliveryFailed(order.id(), done, Text.truncate(error, 500))
                .whenComplete((ok, dbError) -> plugin.sync(() -> {
                    Configs cfg = plugin.configs();
                    Messages messages = cfg.messages();
                    Ph ph = Placeholders.order(order, cfg.settings()).put("error", error).put("done", done);
                    if (dbError != null || !Boolean.TRUE.equals(ok)) {
                        plugin.getLogger().severe("[Delivery] could not store the FAILED state of order #"
                                + order.id() + "; it will be marked FAILED on the next restart.");
                    }
                    plugin.broadcast("jstore.approve", "delivery-failed", ph);
                    if (actor != null && !(actor instanceof Player)) {
                        messages.send(actor, "delivery-failed", ph);
                    }
                    Player player = Bukkit.getPlayer(order.playerUuid());
                    if (player != null) {
                        messages.send(player, "delivery-failed-player", ph);
                    }
                    after.run();
                }));
    }
}

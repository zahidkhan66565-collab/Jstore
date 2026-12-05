package com.jstore.command;

import com.jstore.JStorePlugin;
import com.jstore.config.Configs;
import com.jstore.config.Messages;
import com.jstore.database.OrderQuery;
import com.jstore.gui.OrdersMenu;
import com.jstore.model.Order;
import com.jstore.model.OrderStatus;
import com.jstore.util.Ph;
import com.jstore.util.Placeholders;
import org.bukkit.command.Command;
import org.bukkit.command.CommandSender;
import org.bukkit.command.TabExecutor;
import org.bukkit.entity.Player;

import java.util.List;
import java.util.Locale;

/**
 * /storeorders                       your own orders
 * /storeorders cancel &lt;id&gt;          cancel one of your pending orders
 * /storeorders all|pending|approved|rejected|failed|expired|cancelled|refunded   everybody's orders (jstore.orders)
 */
public final class StoreOrdersCommand implements TabExecutor {
    private static final List<String> FILTERS = List.of("all", "pending", "approved", "rejected", "failed", "expired",
            "cancelled", "refunded");

    private final JStorePlugin plugin;

    public StoreOrdersCommand(JStorePlugin plugin) {
        this.plugin = plugin;
    }

    @Override
    public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        Messages messages = plugin.configs().messages();
        if (args.length == 0) {
            if (!(sender instanceof Player player)) {
                messages.send(sender, "players-only");
                return true;
            }
            if (!player.hasPermission("jstore.use")) {
                messages.send(player, "no-permission");
                return true;
            }
            new OrdersMenu(plugin, player, OrdersMenu.Mode.PLAYER, null, 1).show();
            return true;
        }

        if (args[0].equalsIgnoreCase("cancel")) {
            cancel(sender, args);
            return true;
        }

        if (!sender.hasPermission("jstore.orders")) {
            messages.send(sender, "no-permission");
            return true;
        }
        String arg = args[0].toLowerCase(Locale.ROOT);
        if (!FILTERS.contains(arg) || args.length > 1) {
            messages.send(sender, "orders-usage");
            return true;
        }
        OrderStatus filter = arg.equals("all") ? null : OrderStatus.valueOf(arg.toUpperCase(Locale.ROOT));

        if (sender instanceof Player player) {
            new OrdersMenu(plugin, player, OrdersMenu.Mode.ADMIN, filter, 1).show();
            return true;
        }
        // Console: plain text list of the newest orders.
        plugin.repository().list(new OrderQuery(null, filter, 25, 0))
                .whenComplete((page, error) -> plugin.sync(() -> {
                    if (error != null) {
                        plugin.databaseError(sender, error);
                        return;
                    }
                    Configs cfg = plugin.configs();
                    if (page.orders().isEmpty()) {
                        cfg.messages().send(sender, "orders-empty");
                        return;
                    }
                    cfg.messages().send(sender, "orders-header", new Ph().put("total", page.total())
                            .put("shown", page.orders().size()));
                    for (Order order : page.orders()) {
                        cfg.messages().send(sender, "order-line", Placeholders.order(order, cfg.settings()));
                    }
                }));
        return true;
    }

    private void cancel(CommandSender sender, String[] args) {
        Messages messages = plugin.configs().messages();
        if (!(sender instanceof Player player)) {
            messages.send(sender, "players-only");
            return;
        }
        if (!player.hasPermission("jstore.use")) {
            messages.send(player, "no-permission");
            return;
        }
        if (args.length != 2) {
            messages.send(player, "usage-cancel");
            return;
        }
        int id;
        try {
            id = Integer.parseInt(args[1]);
        } catch (NumberFormatException e) {
            messages.send(player, "invalid-order-id");
            return;
        }
        if (id <= 0) {
            messages.send(player, "invalid-order-id");
            return;
        }
        plugin.orderService().cancel(player, id, () -> { });
    }

    @Override
    public List<String> onTabComplete(CommandSender sender, Command command, String alias, String[] args) {
        if (args.length != 1) {
            return List.of();
        }
        java.util.ArrayList<String> options = new java.util.ArrayList<>();
        options.add("cancel");
        if (sender.hasPermission("jstore.orders")) {
            options.addAll(FILTERS);
        }
        return JStoreCommand.filter(options, args[0]);
    }
}

package com.jstore.command;

import com.jstore.JStorePlugin;
import com.jstore.config.Messages;
import com.jstore.database.OrderQuery;
import com.jstore.model.Order;
import com.jstore.model.OrderStatus;
import org.bukkit.command.Command;
import org.bukkit.command.CommandSender;
import org.bukkit.command.TabExecutor;
import org.bukkit.entity.Player;

import java.util.List;
import java.util.Locale;

/**
 * /storepay &lt;order_id&gt; &lt;reference&gt;  attach your payment reference (UTR) to a pending order
 * /storepay qr [order_id]                 get the payment QR code as a map (expires after a few minutes)
 *
 * A reference is only a note for the administrator. It never approves an order.
 */
public final class StorePayCommand implements TabExecutor {
    private final JStorePlugin plugin;

    public StorePayCommand(JStorePlugin plugin) {
        this.plugin = plugin;
    }

    @Override
    public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        Messages messages = plugin.configs().messages();
        if (!(sender instanceof Player player)) {
            messages.send(sender, "players-only");
            return true;
        }
        if (!player.hasPermission("jstore.use")) {
            messages.send(player, "no-permission");
            return true;
        }
        if (args.length >= 1 && args[0].equalsIgnoreCase("qr")) {
            qr(player, args);
            return true;
        }
        if (args.length != 2) {
            messages.send(player, "payment-reference-usage");
            return true;
        }
        Integer id = parseId(args[0]);
        if (id == null) {
            messages.send(player, "invalid-order-id");
            return true;
        }
        plugin.orderService().setReference(player, id, args[1]);
        return true;
    }

    private static Integer parseId(String text) {
        try {
            int id = Integer.parseInt(text);
            return id > 0 ? id : null;
        } catch (NumberFormatException e) {
            return null;
        }
    }

    private void qr(Player player, String[] args) {
        Messages messages = plugin.configs().messages();
        if (args.length > 2) {
            messages.send(player, "payment-reference-usage");
            return;
        }
        if (args.length == 2) {
            Integer id = parseId(args[1]);
            if (id == null) {
                messages.send(player, "invalid-order-id");
                return;
            }
            plugin.repository().find(id).whenComplete((order, error) -> plugin.sync(() -> {
                if (error != null) {
                    plugin.databaseError(player, error);
                    return;
                }
                if (order.isEmpty() || !order.get().playerUuid().equals(player.getUniqueId())
                        || order.get().status() != OrderStatus.PENDING) {
                    plugin.configs().messages().send(player, "order-not-pending");
                    return;
                }
                plugin.qr().give(player, order.get());
            }));
            return;
        }
        // No id: use the newest pending order of the player, or the static image if there is none.
        plugin.repository().list(new OrderQuery(player.getUniqueId(), OrderStatus.PENDING, 5, 0))
                .whenComplete((page, error) -> plugin.sync(() -> {
                    if (error != null) {
                        plugin.databaseError(player, error);
                        return;
                    }
                    Order mine = null;
                    for (Order order : page.orders()) {
                        if (order.playerUuid().equals(player.getUniqueId())) {
                            mine = order;
                            break;
                        }
                    }
                    plugin.qr().give(player, mine);
                }));
    }

    @Override
    public List<String> onTabComplete(CommandSender sender, Command command, String alias, String[] args) {
        if (args.length == 1 && sender.hasPermission("jstore.use")) {
            return JStoreCommand.filter(List.of("qr"), args[0].toLowerCase(Locale.ROOT));
        }
        return List.of();
    }
}

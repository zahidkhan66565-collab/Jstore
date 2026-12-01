package com.jstore.command;

import com.jstore.JStorePlugin;
import com.jstore.config.Messages;
import org.bukkit.command.Command;
import org.bukkit.command.CommandSender;
import org.bukkit.command.TabExecutor;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;

import java.util.List;
import java.util.Locale;

/**
 * /storepay &lt;order_id&gt; &lt;reference&gt;  - attach your payment reference (UTR) to a pending order
 * /storepay qr                          - get the payment QR code as a map item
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
        if (args.length == 1 && args[0].equalsIgnoreCase("qr")) {
            ItemStack map = plugin.qr().createItem(player);
            if (map == null) {
                messages.send(player, "payment-qr-unavailable");
                return true;
            }
            player.getInventory().addItem(map).values()
                    .forEach(left -> player.getWorld().dropItemNaturally(player.getLocation(), left));
            messages.send(player, "payment-qr-given");
            return true;
        }
        if (args.length != 2) {
            messages.send(player, "payment-reference-usage");
            return true;
        }
        int id;
        try {
            id = Integer.parseInt(args[0]);
        } catch (NumberFormatException e) {
            messages.send(player, "invalid-order-id");
            return true;
        }
        if (id <= 0) {
            messages.send(player, "invalid-order-id");
            return true;
        }
        plugin.orderService().setReference(player, id, args[1]);
        return true;
    }

    @Override
    public List<String> onTabComplete(CommandSender sender, Command command, String alias, String[] args) {
        if (args.length == 1 && sender.hasPermission("jstore.use")) {
            return JStoreCommand.filter(List.of("qr"), args[0].toLowerCase(Locale.ROOT));
        }
        return List.of();
    }
}

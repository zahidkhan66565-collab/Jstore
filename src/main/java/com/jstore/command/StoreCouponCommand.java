package com.jstore.command;

import com.jstore.JStorePlugin;
import com.jstore.config.Messages;
import com.jstore.model.Coupon;
import com.jstore.util.Ph;
import org.bukkit.command.Command;
import org.bukkit.command.CommandSender;
import org.bukkit.command.TabExecutor;
import org.bukkit.entity.Player;

import java.util.List;

/** /storecoupon &lt;code&gt; arms a coupon for your next purchase; /storecoupon clear removes it. */
public final class StoreCouponCommand implements TabExecutor {
    private final JStorePlugin plugin;

    public StoreCouponCommand(JStorePlugin plugin) {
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
        if (args.length == 0) {
            Coupon active = plugin.couponService().active(player.getUniqueId());
            if (active == null) {
                messages.send(player, "usage-coupon");
            } else {
                messages.send(player, "coupon-applied", new Ph().put("code", active.code())
                        .put("discount", plugin.couponService().describe(active)));
            }
            return true;
        }
        if (args.length != 1) {
            messages.send(player, "usage-coupon");
            return true;
        }
        if (args[0].equalsIgnoreCase("clear")) {
            plugin.couponService().clear(player.getUniqueId());
            messages.send(player, "coupon-removed");
            return true;
        }
        plugin.couponService().apply(player, args[0]);
        return true;
    }

    @Override
    public List<String> onTabComplete(CommandSender sender, Command command, String alias, String[] args) {
        return args.length == 1 && sender.hasPermission("jstore.use")
                ? JStoreCommand.filter(List.of("clear"), args[0]) : List.of();
    }
}

package com.jstore.command;

import com.jstore.JStorePlugin;
import com.jstore.config.Configs;
import com.jstore.config.Messages;
import com.jstore.gui.ConfirmMenu;
import com.jstore.model.Category;
import com.jstore.model.Product;
import com.jstore.service.PlayerLookup;
import com.jstore.util.Ph;
import org.bukkit.Bukkit;
import org.bukkit.command.Command;
import org.bukkit.command.CommandSender;
import org.bukkit.command.TabExecutor;
import org.bukkit.entity.Player;

import java.util.ArrayList;
import java.util.List;

/** /storegift &lt;player&gt; &lt;category&gt; &lt;product&gt; - buy a product for another player (also works for offline players). */
public final class StoreGiftCommand implements TabExecutor {
    private final JStorePlugin plugin;

    public StoreGiftCommand(JStorePlugin plugin) {
        this.plugin = plugin;
    }

    @Override
    public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        Configs cfg = plugin.configs();
        Messages messages = cfg.messages();
        if (!(sender instanceof Player player)) {
            messages.send(sender, "players-only");
            return true;
        }
        if (!player.hasPermission("jstore.gift")) {
            messages.send(player, "no-permission");
            return true;
        }
        if (!cfg.settings().giftsEnabled()) {
            messages.send(player, "gift-not-allowed");
            return true;
        }
        if (args.length != 3) {
            messages.send(player, "usage-gift");
            return true;
        }
        Product product = cfg.catalog().find(args[1], args[2]);
        if (product == null || !product.enabled()) {
            messages.send(player, "invalid-product");
            return true;
        }
        if (!product.giftable()) {
            messages.send(player, "gift-not-allowed");
            return true;
        }
        PlayerLookup.Found target = PlayerLookup.find(args[0]);
        if (target == null) {
            messages.send(player, "gift-player-not-found", new Ph().put("player", args[0]));
            return true;
        }
        if (target.uuid().equals(player.getUniqueId())) {
            messages.send(player, "gift-self");
            return true;
        }
        new ConfirmMenu(plugin, player, product.categoryId(), product.id(), target.uuid(), target.name()).show();
        return true;
    }

    @Override
    public List<String> onTabComplete(CommandSender sender, Command command, String alias, String[] args) {
        if (!sender.hasPermission("jstore.gift")) {
            return List.of();
        }
        List<String> out = new ArrayList<>();
        if (args.length == 1) {
            for (Player p : Bukkit.getOnlinePlayers()) {
                out.add(p.getName());
            }
            return JStoreCommand.filter(out, args[0]);
        }
        Configs cfg = plugin.configs();
        if (args.length == 2) {
            for (Category category : cfg.catalog().categories()) {
                out.add(category.id());
            }
            return JStoreCommand.filter(out, args[1]);
        }
        if (args.length == 3) {
            Category category = cfg.catalog().category(args[1]);
            if (category != null) {
                for (Product product : category.enabledProducts()) {
                    out.add(product.id());
                }
            }
            return JStoreCommand.filter(out, args[2]);
        }
        return out;
    }
}

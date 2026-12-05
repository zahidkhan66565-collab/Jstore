package com.jstore.command;

import com.jstore.JStorePlugin;
import com.jstore.gui.MainMenu;
import org.bukkit.command.Command;
import org.bukkit.command.CommandSender;
import org.bukkit.command.TabExecutor;
import org.bukkit.entity.Player;

import java.util.List;

/** /store - opens the store GUI. */
public final class StoreCommand implements TabExecutor {
    private final JStorePlugin plugin;

    public StoreCommand(JStorePlugin plugin) {
        this.plugin = plugin;
    }

    @Override
    public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        if (!(sender instanceof Player player)) {
            plugin.configs().messages().send(sender, "players-only");
            return true;
        }
        if (!player.hasPermission("jstore.use")) {
            plugin.configs().messages().send(player, "no-permission");
            return true;
        }
        new MainMenu(plugin, player, 1, true).show();
        return true;
    }

    @Override
    public List<String> onTabComplete(CommandSender sender, Command command, String alias, String[] args) {
        return List.of();
    }
}

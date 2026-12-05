package com.jstore.command;

import com.jstore.JStorePlugin;
import com.jstore.config.Messages;
import org.bukkit.command.Command;
import org.bukkit.command.CommandSender;
import org.bukkit.command.TabExecutor;

import java.util.List;

/** /storehelp - lists the commands the sender may use. */
public final class StoreHelpCommand implements TabExecutor {
    private final JStorePlugin plugin;

    public StoreHelpCommand(JStorePlugin plugin) {
        this.plugin = plugin;
    }

    @Override
    public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        sendHelp(plugin, sender);
        return true;
    }

    static void sendHelp(JStorePlugin plugin, CommandSender sender) {
        Messages messages = plugin.configs().messages();
        if (!sender.hasPermission("jstore.use")) {
            messages.send(sender, "no-permission");
            return;
        }
        messages.send(sender, "help-player");
        if (StoreAdminCommand.hasAnyAdminPermission(sender)) {
            messages.send(sender, "help-admin");
        }
    }

    @Override
    public List<String> onTabComplete(CommandSender sender, Command command, String alias, String[] args) {
        return List.of();
    }
}

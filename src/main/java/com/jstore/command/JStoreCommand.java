package com.jstore.command;

import com.jstore.JStorePlugin;
import com.jstore.config.Messages;
import com.jstore.util.Ph;
import org.bukkit.command.Command;
import org.bukkit.command.CommandSender;
import org.bukkit.command.TabExecutor;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/** /jstore reload | version | help */
public final class JStoreCommand implements TabExecutor {
    private final JStorePlugin plugin;

    public JStoreCommand(JStorePlugin plugin) {
        this.plugin = plugin;
    }

    @Override
    @SuppressWarnings("deprecation")
    public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        Messages messages = plugin.configs().messages();
        String sub = args.length == 0 ? "help" : args[0].toLowerCase(Locale.ROOT);
        switch (sub) {
            case "reload" -> {
                if (!sender.hasPermission("jstore.reload")) {
                    messages.send(sender, "no-permission");
                } else {
                    plugin.reload(sender, false);
                }
            }
            case "check" -> {
                if (!sender.hasPermission("jstore.reload")) {
                    messages.send(sender, "no-permission");
                } else {
                    plugin.reload(sender, true);
                }
            }
            case "version" -> {
                if (!sender.hasPermission("jstore.use")) {
                    messages.send(sender, "no-permission");
                } else {
                    messages.send(sender, "version", new Ph().put("version", plugin.getDescription().getVersion()));
                }
            }
            case "help" -> StoreHelpCommand.sendHelp(plugin, sender);
            default -> messages.send(sender, "unknown-subcommand");
        }
        return true;
    }

    @Override
    public List<String> onTabComplete(CommandSender sender, Command command, String alias, String[] args) {
        if (args.length != 1) {
            return List.of();
        }
        List<String> options = new ArrayList<>();
        if (sender.hasPermission("jstore.use")) {
            options.add("help");
            options.add("version");
        }
        if (sender.hasPermission("jstore.reload")) {
            options.add("reload");
            options.add("check");
        }
        return filter(options, args[0]);
    }

    static List<String> filter(List<String> options, String prefix) {
        String lower = prefix.toLowerCase(Locale.ROOT);
        return options.stream().filter(option -> option.toLowerCase(Locale.ROOT).startsWith(lower)).toList();
    }
}

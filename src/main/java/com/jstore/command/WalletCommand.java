package com.jstore.command;

import com.jstore.JStorePlugin;
import com.jstore.config.Configs;
import com.jstore.config.Messages;
import com.jstore.model.LedgerEntry;
import com.jstore.util.Ph;
import com.jstore.util.Pricing;
import com.jstore.util.Text;
import org.bukkit.command.Command;
import org.bukkit.command.CommandSender;
import org.bukkit.command.TabExecutor;
import org.bukkit.entity.Player;

import java.util.List;
import java.util.Locale;

/** /wallet (balance), /wallet history, /wallet topup &lt;amount&gt; */
public final class WalletCommand implements TabExecutor {
    private final JStorePlugin plugin;

    public WalletCommand(JStorePlugin plugin) {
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
        if (!player.hasPermission("jstore.use")) {
            messages.send(player, "no-permission");
            return true;
        }
        if (!cfg.settings().walletEnabled()) {
            messages.send(player, "wallet-disabled");
            return true;
        }
        String sub = args.length == 0 ? "balance" : args[0].toLowerCase(Locale.ROOT);
        switch (sub) {
            case "balance" -> plugin.wallets().balance(player.getUniqueId())
                    .whenComplete((cents, error) -> plugin.sync(() -> {
                        if (error != null) {
                            plugin.databaseError(player, error);
                            return;
                        }
                        plugin.walletService().refresh(player.getUniqueId());
                        plugin.configs().messages().send(player, "wallet-balance",
                                new Ph().put("balance", plugin.walletService().format(cents)));
                    }));
            case "history" -> plugin.wallets().ledger(player.getUniqueId(), 8)
                    .whenComplete((entries, error) -> plugin.sync(() -> {
                        if (error != null) {
                            plugin.databaseError(player, error);
                            return;
                        }
                        Messages current = plugin.configs().messages();
                        if (entries.isEmpty()) {
                            current.send(player, "wallet-history-empty");
                            return;
                        }
                        current.send(player, "wallet-history-header");
                        for (LedgerEntry entry : entries) {
                            current.send(player, "wallet-history-line", new Ph()
                                    .put("amount", (entry.deltaCents() >= 0 ? "+" : "-")
                                            + plugin.walletService().format(Math.abs(entry.deltaCents())))
                                    .put("balance", plugin.walletService().format(entry.balanceAfterCents()))
                                    .put("reason", entry.reason())
                                    .put("order", entry.orderId() == null ? "-" : "#" + entry.orderId())
                                    .put("time", Text.time(entry.createdAt())));
                        }
                    }));
            case "topup" -> {
                if (args.length != 2) {
                    messages.send(player, "usage-topup");
                    return true;
                }
                double amount;
                try {
                    amount = Double.parseDouble(args[1]);
                } catch (NumberFormatException e) {
                    messages.send(player, "invalid-number");
                    return true;
                }
                if (Double.isNaN(amount) || Double.isInfinite(amount)) {
                    messages.send(player, "invalid-number");
                    return true;
                }
                plugin.orderService().createTopup(player, Pricing.round2(amount));
            }
            default -> messages.send(player, "usage-wallet");
        }
        return true;
    }

    @Override
    public List<String> onTabComplete(CommandSender sender, Command command, String alias, String[] args) {
        return args.length == 1 && sender.hasPermission("jstore.use")
                ? JStoreCommand.filter(List.of("balance", "history", "topup"), args[0]) : List.of();
    }
}

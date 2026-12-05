package com.jstore.integration;

import com.jstore.JStorePlugin;
import com.jstore.util.Money;
import com.jstore.util.Pricing;
import me.clip.placeholderapi.expansion.PlaceholderExpansion;
import org.bukkit.OfflinePlayer;

/**
 * PlaceholderAPI support (optional). Placeholders: %jstore_wallet%, %jstore_wallet_formatted%, %jstore_pending%.
 * Only loaded when PlaceholderAPI is installed.
 */
@SuppressWarnings("deprecation")
public final class JStoreExpansion extends PlaceholderExpansion {
    private final JStorePlugin plugin;

    public JStoreExpansion(JStorePlugin plugin) {
        this.plugin = plugin;
    }

    @Override
    public String getIdentifier() {
        return "jstore";
    }

    @Override
    public String getAuthor() {
        return "Developer_Jahid19";
    }

    @Override
    public String getVersion() {
        return plugin.getDescription().getVersion();
    }

    @Override
    public boolean persist() {
        return true;
    }

    @Override
    public String onRequest(OfflinePlayer player, String params) {
        switch (params.toLowerCase()) {
            case "pending":
                return Integer.toString(plugin.pendingCount());
            case "wallet": {
                Long cents = player == null ? null : plugin.walletService().cached(player.getUniqueId());
                return Money.plain(Pricing.fromCents(cents == null ? 0 : cents));
            }
            case "wallet_formatted": {
                Long cents = player == null ? null : plugin.walletService().cached(player.getUniqueId());
                return plugin.walletService().format(cents == null ? 0 : cents);
            }
            default:
                return null;
        }
    }
}

package com.jstore.integration;

import com.jstore.JStorePlugin;
import com.jstore.config.Settings;
import com.jstore.model.Order;
import com.jstore.model.OrderKind;
import com.jstore.util.Text;

/** Sends order events to Discord and Telegram (each channel has its own on/off switches in config.yml). */
public final class Integrations {
    private final JStorePlugin plugin;
    private final DiscordService discord;
    private final TelegramService telegram;

    public Integrations(JStorePlugin plugin) {
        this.plugin = plugin;
        this.discord = new DiscordService(plugin);
        this.telegram = new TelegramService(plugin);
    }

    public void start() {
        telegram.start();
    }

    public void stop() {
        telegram.stop();
    }

    public boolean telegramActive() {
        return telegram.isActive();
    }

    private static String summary(Order order, Settings settings) {
        String what = order.kind() == OrderKind.TOPUP ? "wallet top-up" : Text.strip(order.productName());
        return "#" + order.id() + " " + order.playerName()
                + (order.isGift() ? " (gift for " + order.recipientName() + ")" : "")
                + " - " + what + " - " + settings.money(order.price());
    }

    public void newOrder(Order order) {
        Settings settings = plugin.configs().settings();
        if (settings.discordEnabled() && settings.discordEvents().newOrder()) {
            discord.send("New order " + summary(order, settings));
        }
        if (settings.telegramEnabled() && settings.telegramEvents().newOrder()) {
            telegram.sendOrderCard(order, "New order");
        }
    }

    /** The player sent a payment reference: show the admin the reference so they can verify the payment. */
    public void referenceSet(Order order) {
        Settings settings = plugin.configs().settings();
        if (settings.telegramEnabled() && settings.telegramEvents().newOrder()) {
            telegram.sendOrderCard(order, "Payment reference received for order");
        }
    }

    public void approved(Order order) {
        Settings settings = plugin.configs().settings();
        if (settings.discordEnabled() && settings.discordEvents().approved()) {
            discord.send("Order approved " + summary(order, settings) + " by " + order.adminName());
        }
        if (settings.telegramEnabled() && settings.telegramEvents().approved()) {
            telegram.sendNotice("Order approved " + summary(order, settings) + " by " + order.adminName());
        }
    }

    public void deliveryFailed(Order order, String error) {
        Settings settings = plugin.configs().settings();
        String text = "DELIVERY FAILED " + summary(order, settings) + "\n" + Text.truncate(error, 400)
                + "\nFix it, then run /storeadmin retry " + order.id();
        if (settings.discordEnabled() && settings.discordEvents().deliveryFailed()) {
            discord.send(text);
        }
        if (settings.telegramEnabled() && settings.telegramEvents().deliveryFailed()) {
            telegram.sendNotice(text);
        }
    }
}

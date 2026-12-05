package com.jstore.integration;

import com.jstore.JStorePlugin;
import com.jstore.service.Actor;
import com.jstore.util.Ph;
import com.jstore.util.Text;

/** An administrator acting through the Telegram bot. Replies go back to the same chat. */
final class TelegramActor implements Actor {
    private final JStorePlugin plugin;
    private final TelegramService telegram;
    private final long chatId;
    private final String name;

    TelegramActor(JStorePlugin plugin, TelegramService telegram, long chatId, String displayName) {
        this.plugin = plugin;
        this.telegram = telegram;
        this.chatId = chatId;
        String clean = displayName == null ? "admin" : displayName.replaceAll("[^A-Za-z0-9_.\\-]", "");
        this.name = "telegram:" + (clean.isEmpty() ? "admin" : Text.truncate(clean, 24));
    }

    @Override
    public String name() {
        return name;
    }

    @Override
    public void send(String key, Ph ph) {
        String text = String.join("\n", plugin.configs().messages().lines(key, ph));
        telegram.sendText(chatId, Text.strip(text));
    }
}

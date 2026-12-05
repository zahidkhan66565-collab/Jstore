package com.jstore.integration;

import com.jstore.JStorePlugin;
import com.jstore.config.Settings;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;

/** Posts short messages to a Discord channel webhook. The webhook URL is a secret and is never logged. */
public final class DiscordService {
    private final JStorePlugin plugin;
    private final HttpClient client = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(10)).build();

    public DiscordService(JStorePlugin plugin) {
        this.plugin = plugin;
    }

    public void send(String text) {
        Settings settings = plugin.configs().settings();
        if (!settings.discordEnabled()) {
            return;
        }
        String body = "{\"content\":" + quote(text) + ",\"allowed_mentions\":{\"parse\":[]}}";
        HttpRequest request;
        try {
            request = HttpRequest.newBuilder(URI.create(settings.discordWebhook()))
                    .timeout(Duration.ofSeconds(10))
                    .header("Content-Type", "application/json")
                    .POST(HttpRequest.BodyPublishers.ofString(body))
                    .build();
        } catch (IllegalArgumentException e) {
            plugin.getLogger().warning("[Discord] the webhook URL in secrets.yml is not valid.");
            return;
        }
        client.sendAsync(request, HttpResponse.BodyHandlers.discarding()).whenComplete((response, error) -> {
            if (error != null) {
                plugin.getLogger().warning("[Discord] could not send a message (" + error.getClass().getSimpleName() + ")");
            } else if (response.statusCode() >= 300) {
                plugin.getLogger().warning("[Discord] the webhook answered with HTTP " + response.statusCode());
            }
        });
    }

    /** Escapes text for a JSON string. */
    static String quote(String text) {
        StringBuilder sb = new StringBuilder("\"");
        for (char c : text.toCharArray()) {
            switch (c) {
                case '"' -> sb.append("\\\"");
                case '\\' -> sb.append("\\\\");
                case '\n' -> sb.append("\\n");
                case '\r' -> sb.append("\\r");
                case '\t' -> sb.append("\\t");
                default -> {
                    if (c < 0x20) {
                        sb.append(String.format("\\u%04x", (int) c));
                    } else {
                        sb.append(c);
                    }
                }
            }
        }
        return sb.append('"').toString();
    }
}

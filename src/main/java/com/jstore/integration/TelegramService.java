package com.jstore.integration;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.jstore.JStorePlugin;
import com.jstore.config.Settings;
import com.jstore.database.OrderQuery;
import com.jstore.model.Order;
import com.jstore.model.OrderStatus;
import com.jstore.service.Actor;
import com.jstore.util.Text;

import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.List;
import java.util.Set;

/**
 * Telegram bot for approving orders from a phone. It only makes outgoing HTTPS requests (long polling), so no port
 * has to be opened. Only the Telegram user ids listed in config.yml can use the buttons. The bot token is a secret:
 * it is read from secrets.yml and never written to the log.
 */
public final class TelegramService {
    private final JStorePlugin plugin;
    private final HttpClient client = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(10)).build();
    private volatile boolean running;
    private Thread poller;
    private long offset;
    private long lastErrorLog;

    public TelegramService(JStorePlugin plugin) {
        this.plugin = plugin;
    }

    public boolean isActive() {
        return running;
    }

    public void start() {
        if (running || !plugin.configs().settings().telegramEnabled()) {
            return;
        }
        running = true;
        poller = new Thread(this::pollLoop, "JStore-Telegram");
        poller.setDaemon(true);
        poller.start();
        plugin.getLogger().info("[Telegram] approval bot started.");
    }

    public void stop() {
        running = false;
        if (poller != null) {
            poller.interrupt();
        }
    }

    // ------------------------------------------------------------------ sending

    private URI endpoint(String method, String query) {
        String token = plugin.configs().settings().telegramToken();
        return URI.create("https://api.telegram.org/bot" + token + "/" + method + (query == null ? "" : "?" + query));
    }

    private void post(String method, JsonObject body) {
        if (!plugin.configs().settings().telegramEnabled()) {
            return;
        }
        HttpRequest request = HttpRequest.newBuilder(endpoint(method, null))
                .timeout(Duration.ofSeconds(15))
                .header("Content-Type", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString(body.toString()))
                .build();
        client.sendAsync(request, HttpResponse.BodyHandlers.discarding()).whenComplete((response, error) -> {
            if (error != null) {
                logError("send", error);
            }
        });
    }

    private void logError(String what, Throwable error) {
        long now = System.currentTimeMillis();
        if (now - lastErrorLog > 60_000) {
            lastErrorLog = now;
            // Only the exception type is logged: messages can contain the request URL, which holds the token.
            plugin.getLogger().warning("[Telegram] " + what + " failed (" + error.getClass().getSimpleName() + ")");
        }
    }

    public void sendText(long chatId, String text) {
        JsonObject body = new JsonObject();
        body.addProperty("chat_id", chatId);
        body.addProperty("text", Text.truncate(text, 3500));
        post("sendMessage", body);
    }

    /** Sends an order with Approve / Reject buttons to every configured admin. */
    public void sendOrderCard(Order order, String headline) {
        Settings settings = plugin.configs().settings();
        if (!settings.telegramEnabled()) {
            return;
        }
        StringBuilder text = new StringBuilder(headline).append(" #").append(order.id()).append('\n')
                .append("Player: ").append(order.playerName());
        if (order.isGift()) {
            text.append(" -> gift for ").append(order.recipientName());
        }
        text.append('\n').append("Product: ").append(order.productName()).append('\n')
                .append("Amount: ").append(settings.money(order.price()));
        if (order.couponCode() != null) {
            text.append(" (coupon ").append(order.couponCode()).append(')');
        }
        text.append('\n').append("Payment reference: ")
                .append(order.paymentReference() == null ? "not sent yet" : order.paymentReference()).append('\n')
                .append("Status: ").append(order.status().name())
                .append("\nCheck the money in your account before approving.");

        JsonArray row = new JsonArray();
        row.add(button("Approve", "a:" + order.id()));
        row.add(button("Reject", "r:" + order.id()));
        JsonArray keyboard = new JsonArray();
        keyboard.add(row);
        JsonObject markup = new JsonObject();
        markup.add("inline_keyboard", keyboard);

        for (long adminId : settings.telegramAdminIds()) {
            JsonObject body = new JsonObject();
            body.addProperty("chat_id", adminId);
            body.addProperty("text", text.toString());
            body.add("reply_markup", markup);
            post("sendMessage", body);
        }
    }

    public void sendNotice(String text) {
        for (long adminId : plugin.configs().settings().telegramAdminIds()) {
            sendText(adminId, text);
        }
    }

    private static JsonObject button(String label, String data) {
        JsonObject button = new JsonObject();
        button.addProperty("text", label);
        button.addProperty("callback_data", data);
        return button;
    }

    // ------------------------------------------------------------------ receiving

    private void pollLoop() {
        while (running) {
            try {
                String query = "timeout=25&offset=" + offset + "&allowed_updates="
                        + URLEncoder.encode("[\"callback_query\",\"message\"]", StandardCharsets.UTF_8);
                HttpRequest request = HttpRequest.newBuilder(endpoint("getUpdates", query))
                        .timeout(Duration.ofSeconds(40)).GET().build();
                HttpResponse<String> response = client.send(request, HttpResponse.BodyHandlers.ofString());
                if (response.statusCode() != 200) {
                    logError("poll (HTTP " + response.statusCode() + ")", new IllegalStateException());
                    Thread.sleep(10_000);
                    continue;
                }
                JsonObject root = JsonParser.parseString(response.body()).getAsJsonObject();
                JsonElement result = root.get("result");
                if (result != null && result.isJsonArray()) {
                    for (JsonElement element : result.getAsJsonArray()) {
                        JsonObject update = element.getAsJsonObject();
                        offset = Math.max(offset, update.get("update_id").getAsLong() + 1);
                        try {
                            handle(update);
                        } catch (RuntimeException e) {
                            logError("handle an update", e);
                        }
                    }
                }
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                return;
            } catch (Exception e) {
                logError("poll", e);
                try {
                    Thread.sleep(10_000);
                } catch (InterruptedException interrupted) {
                    Thread.currentThread().interrupt();
                    return;
                }
            }
        }
    }

    private void handle(JsonObject update) {
        Set<Long> admins = plugin.configs().settings().telegramAdminIds();
        if (update.has("callback_query")) {
            JsonObject callback = update.getAsJsonObject("callback_query");
            JsonObject from = callback.getAsJsonObject("from");
            long userId = from.get("id").getAsLong();
            String callbackId = callback.get("id").getAsString();
            String data = callback.has("data") ? callback.get("data").getAsString() : "";
            answerCallback(callbackId, admins.contains(userId) ? "Working on it..." : "You are not allowed to do this.");
            if (!admins.contains(userId)) {
                return;
            }
            long chatId = callback.getAsJsonObject("message").getAsJsonObject("chat").get("id").getAsLong();
            String name = from.has("username") ? from.get("username").getAsString()
                    : (from.has("first_name") ? from.get("first_name").getAsString() : "admin");
            handleAction(data, chatId, name);
            return;
        }
        if (update.has("message")) {
            JsonObject message = update.getAsJsonObject("message");
            if (!message.has("text") || !message.has("from")) {
                return;
            }
            long userId = message.getAsJsonObject("from").get("id").getAsLong();
            long chatId = message.getAsJsonObject("chat").get("id").getAsLong();
            String text = message.get("text").getAsString().trim();
            if (text.startsWith("/start")) {
                sendText(chatId, "JStore approval bot. Your Telegram id is " + userId
                        + (admins.contains(userId) ? " (allowed)." : " (not in admin-ids of config.yml)."));
            } else if (text.startsWith("/pending") && admins.contains(userId)) {
                plugin.sync(() -> sendPending());
            }
        }
    }

    private void answerCallback(String callbackId, String text) {
        JsonObject body = new JsonObject();
        body.addProperty("callback_query_id", callbackId);
        body.addProperty("text", text);
        post("answerCallbackQuery", body);
    }

    private void handleAction(String data, long chatId, String adminName) {
        int colon = data.indexOf(':');
        if (colon != 1) {
            return;
        }
        int id;
        try {
            id = Integer.parseInt(data.substring(2));
        } catch (NumberFormatException e) {
            return;
        }
        char action = data.charAt(0);
        plugin.sync(() -> {
            Actor actor = new TelegramActor(plugin, this, chatId, adminName);
            if (action == 'a') {
                plugin.orderService().approve(actor, id, () -> { });
            } else if (action == 'r') {
                plugin.orderService().reject(actor, id, "Rejected via Telegram", () -> { });
            }
        });
    }

    private void sendPending() {
        plugin.repository().list(new OrderQuery(null, OrderStatus.PENDING, 5, 0)).whenComplete((page, error) -> {
            if (error != null || page == null) {
                return;
            }
            List<Order> orders = page.orders();
            if (orders.isEmpty()) {
                sendNotice("No pending orders.");
                return;
            }
            for (Order order : orders) {
                sendOrderCard(order, "Pending order");
            }
        });
    }
}

package com.jstore.util;

import com.jstore.config.Settings;
import com.jstore.model.DeliveryStatus;
import com.jstore.model.Order;

public final class Placeholders {
    private Placeholders() {
    }

    public static Ph order(Order o, Settings settings) {
        String delivery = o.deliveryStatus().name();
        if (o.deliveryStatus() == DeliveryStatus.IN_PROGRESS || o.deliveryStatus() == DeliveryStatus.FAILED) {
            delivery = delivery + " (" + o.commandsDone() + " command(s) done)";
        }
        return new Ph()
                .put("id", o.id())
                .put("player", o.playerName())
                .put("uuid", o.playerUuid())
                .put("product", o.productName())
                .put("product_id", o.productId())
                .put("category", o.categoryId())
                .put("price", settings.money(o.price()))
                .put("status", o.status().name())
                .put("status_color", switch (o.status()) {
                    case PENDING -> "&e";
                    case APPROVED -> "&a";
                    case REJECTED -> "&c";
                    case FAILED -> "&4";
                })
                .put("created", Text.time(o.createdAt()))
                .put("processed", Text.time(o.processedAt()))
                .put("admin", o.adminName() == null ? "-" : o.adminName())
                .put("reference", o.paymentReference() == null ? "-" : o.paymentReference())
                .put("method", o.paymentMethod())
                .put("delivery", delivery)
                .put("error", o.deliveryError() == null ? "-" : o.deliveryError());
    }
}

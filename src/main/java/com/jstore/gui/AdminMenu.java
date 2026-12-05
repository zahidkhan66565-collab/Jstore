package com.jstore.gui;

import com.jstore.JStorePlugin;
import com.jstore.config.MenuSettings.Spec;
import com.jstore.database.Stats;
import com.jstore.model.OrderStatus;
import com.jstore.util.Ph;
import org.bukkit.entity.Player;

/** Administration hub. Every button opens something real; counts come from the database. */
public final class AdminMenu extends Menu {

    public AdminMenu(JStorePlugin plugin, Player viewer) {
        super(plugin, viewer);
    }

    @Override
    public void show() {
        if (!viewer.hasPermission("jstore.admin")) {
            msg().send(viewer, "no-permission");
            return;
        }
        plugin.repository().stats().whenComplete((stats, error) -> plugin.sync(() -> {
            if (error != null) {
                plugin.databaseError(viewer, error);
                return;
            }
            render(stats);
        }));
    }

    private void render(Stats stats) {
        Spec spec = cfg().menus().get("admin");
        Ph ph = new Ph()
                .put("total", stats.total())
                .put("pending", stats.pending())
                .put("approved", stats.approved())
                .put("rejected", stats.rejected())
                .put("failed", stats.failed())
                .put("expired", stats.expired())
                .put("cancelled", stats.cancelled())
                .put("refunded", stats.refunded());
        create(spec, ph.apply(spec.title()));

        putButton(spec, "pending", ph, click -> orders(OrderStatus.PENDING));
        putButton(spec, "approved", ph, click -> orders(OrderStatus.APPROVED));
        putButton(spec, "rejected", ph, click -> orders(OrderStatus.REJECTED));
        putButton(spec, "failed", ph, click -> orders(OrderStatus.FAILED));
        putButton(spec, "all", ph, click -> orders(null));
        putButton(spec, "products", ph, click -> go(new AdminProductsMenu(plugin, viewer, 1)));
        putButton(spec, "coupons", ph, click -> {
            if (!viewer.hasPermission("jstore.coupon")) {
                msg().send(viewer, "no-permission");
                return;
            }
            go(new CouponsMenu(plugin, viewer, 1));
        });
        putButton(spec, "stats", ph, click -> go(new StatsMenu(plugin, viewer)));
        putButton(spec, "reload", ph, click -> {
            if (!viewer.hasPermission("jstore.reload")) {
                msg().send(viewer, "no-permission");
                return;
            }
            plugin.sync(() -> {
                plugin.reload(viewer);
                new AdminMenu(plugin, viewer).show();
            });
        });
        putButton(spec, "back", ph, click -> go(new MainMenu(plugin, viewer)));
        putButton(spec, "close", ph, click -> close());
        open();
    }

    private void orders(OrderStatus status) {
        if (!viewer.hasPermission("jstore.orders")) {
            msg().send(viewer, "no-permission");
            return;
        }
        go(new OrdersMenu(plugin, viewer, OrdersMenu.Mode.ADMIN, status, 1));
    }
}

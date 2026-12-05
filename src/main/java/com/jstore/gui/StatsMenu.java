package com.jstore.gui;

import com.jstore.JStorePlugin;
import com.jstore.config.MenuSettings.Spec;
import com.jstore.database.Stats;
import com.jstore.util.Ph;
import org.bukkit.entity.Player;

/** Store statistics read from the database. The statistic items are display-only; back and close work. */
public final class StatsMenu extends Menu {

    public StatsMenu(JStorePlugin plugin, Player viewer) {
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
        Spec spec = cfg().menus().get("stats");
        Ph ph = new Ph()
                .put("total", stats.total())
                .put("pending", stats.pending())
                .put("approved", stats.approved())
                .put("rejected", stats.rejected())
                .put("failed", stats.failed())
                .put("expired", stats.expired())
                .put("cancelled", stats.cancelled())
                .put("refunded", stats.refunded())
                .put("delivered", stats.delivered())
                .put("revenue", cfg().settings().money(stats.revenue()));
        create(spec, ph.apply(spec.title()));
        for (String key : new String[]{"total", "pending", "approved", "rejected", "failed", "expired", "cancelled",
                "refunded", "delivered", "revenue"}) {
            putButton(spec, key, ph, null);
        }
        putButton(spec, "back", ph, click -> go(new AdminMenu(plugin, viewer)));
        putButton(spec, "close", ph, click -> close());
        open();
    }
}

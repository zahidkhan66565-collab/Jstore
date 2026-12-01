package com.jstore.gui;

import com.jstore.JStorePlugin;
import com.jstore.config.Configs;
import com.jstore.config.MenuSettings.Button;
import com.jstore.config.MenuSettings.Spec;
import com.jstore.model.Product;
import com.jstore.util.Ph;
import com.jstore.util.Text;
import org.bukkit.entity.Player;

/** "Do you really want to buy this?" screen. Confirming creates a PENDING order, nothing is delivered. */
public final class ConfirmMenu extends Menu {
    private final String categoryId;
    private final String productId;
    private boolean used;

    public ConfirmMenu(JStorePlugin plugin, Player viewer, String categoryId, String productId) {
        super(plugin, viewer);
        this.categoryId = categoryId;
        this.productId = productId;
    }

    @Override
    public void show() {
        Configs cfg = cfg();
        Product product = cfg.catalog().find(categoryId, productId);
        if (product == null || !product.enabled()) {
            msg().send(viewer, "invalid-product");
            return;
        }
        Spec spec = cfg.menus().get("confirm");
        Ph ph = new Ph()
                .put("product", Text.strip(product.name()))
                .put("price", cfg.settings().money(product.price()))
                .put("category", product.categoryId());
        create(spec, ph.apply(spec.title()));

        Button display = spec.button("product-display");
        if (display != null && display.enabled()) {
            put(display.slot(), Items.product(display, product, cfg.settings()), null);
        }
        putButton(spec, "confirm", ph, click -> {
            if (used) {
                return;
            }
            used = true;
            close();
            plugin.orderService().createOrder(viewer, categoryId, productId);
        });
        putButton(spec, "cancel", ph, click -> go(new CategoryMenu(plugin, viewer, categoryId, 1)));
        open();
    }
}

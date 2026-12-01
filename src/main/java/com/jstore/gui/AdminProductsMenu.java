package com.jstore.gui;

import com.jstore.JStorePlugin;
import com.jstore.config.ConfigManager;
import com.jstore.config.Configs;
import com.jstore.config.MenuSettings.Spec;
import com.jstore.model.Product;
import com.jstore.util.Ph;
import com.jstore.util.Text;
import org.bukkit.entity.Player;

import java.util.List;

/** Product management: lists every product (also disabled ones); clicking a product enables or disables it. */
public final class AdminProductsMenu extends Menu {
    private final int page;

    public AdminProductsMenu(JStorePlugin plugin, Player viewer, int page) {
        super(plugin, viewer);
        this.page = Math.max(1, page);
    }

    @Override
    public void show() {
        if (!viewer.hasPermission("jstore.admin")) {
            msg().send(viewer, "no-permission");
            return;
        }
        Configs cfg = cfg();
        Spec spec = cfg.menus().get("admin-products");
        List<Integer> slots = spec.freeSlots();
        if (slots.isEmpty()) {
            plugin.getLogger().warning("menus.yml 'admin-products' has no usable content-slots.");
            return;
        }
        List<Product> all = cfg.catalog().allProducts();
        int pageSize = slots.size();
        int pages = Math.max(1, (all.size() + pageSize - 1) / pageSize);
        int current = Math.min(page, pages);
        Ph base = new Ph().put("page", current).put("pages", pages).put("total", all.size());
        create(spec, base.apply(spec.title()));

        int from = (current - 1) * pageSize;
        for (int i = 0; i < pageSize && from + i < all.size(); i++) {
            Product product = all.get(from + i);
            Ph extra = new Ph().put("state", msg().text(product.enabled() ? "gui-state-enabled" : "gui-state-disabled", null));
            put(slots.get(i), Items.product(spec.item("product"), product, cfg.settings(), extra),
                    click -> toggle(product, current));
        }

        if (current > 1) {
            putButton(spec, "previous-page", base, click -> go(new AdminProductsMenu(plugin, viewer, current - 1)));
        }
        if (current < pages) {
            putButton(spec, "next-page", base, click -> go(new AdminProductsMenu(plugin, viewer, current + 1)));
        }
        putButton(spec, "back", base, click -> go(new AdminMenu(plugin, viewer)));
        putButton(spec, "close", base, click -> close());
        open();
    }

    private void toggle(Product product, int currentPage) {
        if (!viewer.hasPermission("jstore.add")) {
            msg().send(viewer, "no-permission");
            return;
        }
        boolean enable = !product.enabled();
        ConfigManager.EditResult result = plugin.configManager().setEnabled(product.categoryId(), product.id(), enable);
        Ph ph = new Ph().put("category", product.categoryId()).put("product", Text.strip(product.name()));
        switch (result) {
            case OK -> msg().send(viewer, enable ? "product-enabled" : "product-disabled", ph);
            case CANNOT_ENABLE -> msg().send(viewer, "product-cannot-enable", ph);
            default -> msg().send(viewer, "product-not-found", ph);
        }
        go(new AdminProductsMenu(plugin, viewer, currentPage));
    }
}

package com.jstore.gui;

import com.jstore.JStorePlugin;
import com.jstore.config.Configs;
import com.jstore.config.MenuSettings.Spec;
import com.jstore.model.Category;
import com.jstore.model.Product;
import com.jstore.util.Ph;
import com.jstore.util.Text;
import org.bukkit.entity.Player;

import java.util.List;
import java.util.Map;

/** Products of one category. */
public final class CategoryMenu extends Menu {
    private final String categoryId;
    private final int page;

    public CategoryMenu(JStorePlugin plugin, Player viewer, String categoryId, int page) {
        super(plugin, viewer);
        this.categoryId = categoryId;
        this.page = page;
    }

    @Override
    public void show() {
        Configs cfg = cfg();
        Spec spec = cfg.menus().get("category");
        Category category = cfg.catalog().category(categoryId);
        if (category == null || category.enabledProducts().isEmpty()) {
            msg().send(viewer, "invalid-product");
            return;
        }

        List<Map<Integer, Product>> pages = PageLayout.build(category.enabledProducts(), Product::slot,
                Product::page, spec);
        int current = Math.max(1, Math.min(page, pages.size()));
        Ph base = new Ph()
                .put("category", Text.strip(category.name()))
                .put("page", current)
                .put("pages", pages.size());
        create(spec, base.apply(spec.title()));

        for (Map.Entry<Integer, Product> entry : pages.get(current - 1).entrySet()) {
            Product product = entry.getValue();
            put(entry.getKey(), Items.product(spec.item("product"), product, cfg.settings()),
                    click -> go(new ConfirmMenu(plugin, viewer, product.categoryId(), product.id())));
        }

        if (current > 1) {
            putButton(spec, "previous-page", base,
                    click -> go(new CategoryMenu(plugin, viewer, categoryId, current - 1)));
        }
        if (current < pages.size()) {
            putButton(spec, "next-page", base,
                    click -> go(new CategoryMenu(plugin, viewer, categoryId, current + 1)));
        }
        putButton(spec, "back", base, click -> go(new MainMenu(plugin, viewer)));
        putButton(spec, "close", base, click -> close());
        open();
    }
}

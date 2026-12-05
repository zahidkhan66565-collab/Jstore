package com.jstore.gui;

import com.jstore.JStorePlugin;
import com.jstore.config.Configs;
import com.jstore.config.MenuSettings.Spec;
import com.jstore.model.Category;
import com.jstore.util.Ph;
import org.bukkit.entity.Player;

import java.util.List;
import java.util.Map;

/** Category list (page 1 of the store). */
public final class MainMenu extends Menu {
    private final int page;
    private final boolean announce;

    public MainMenu(JStorePlugin plugin, Player viewer, int page, boolean announce) {
        super(plugin, viewer);
        this.page = page;
        this.announce = announce;
    }

    public MainMenu(JStorePlugin plugin, Player viewer) {
        this(plugin, viewer, 1, false);
    }

    @Override
    public void show() {
        Configs cfg = cfg();
        Spec spec = cfg.menus().get("main");
        List<Category> categories = cfg.catalog().categories().stream()
                .filter(category -> !category.enabledProducts().isEmpty())
                .toList();
        if (categories.isEmpty()) {
            msg().send(viewer, "store-empty");
            return;
        }

        List<Map<Integer, Category>> pages = PageLayout.build(categories, Category::slot, Category::page, spec);
        int current = Math.max(1, Math.min(page, pages.size()));
        Ph base = new Ph().put("page", current).put("pages", pages.size());
        create(spec, base.apply(spec.title()));

        for (Map.Entry<Integer, Category> entry : pages.get(current - 1).entrySet()) {
            Category category = entry.getValue();
            put(entry.getKey(),
                    Items.category(spec.item("category"), category, category.enabledProducts().size()),
                    click -> go(new CategoryMenu(plugin, viewer, category.id(), 1)));
        }

        if (current > 1) {
            putButton(spec, "previous-page", base, click -> go(new MainMenu(plugin, viewer, current - 1, false)));
        }
        if (current < pages.size()) {
            putButton(spec, "next-page", base, click -> go(new MainMenu(plugin, viewer, current + 1, false)));
        }
        putButton(spec, "my-orders", base,
                click -> go(new OrdersMenu(plugin, viewer, OrdersMenu.Mode.PLAYER, null, 1)));
        if (viewer.hasPermission("jstore.admin")) {
            putButton(spec, "admin-panel", base, click -> go(new AdminMenu(plugin, viewer)));
        }
        putButton(spec, "close", base, click -> close());

        if (announce) {
            msg().send(viewer, "store-opened");
        }
        open();
    }
}

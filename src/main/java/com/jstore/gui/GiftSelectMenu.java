package com.jstore.gui;

import com.jstore.JStorePlugin;
import com.jstore.config.MenuSettings.Spec;
import com.jstore.util.Ph;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;

import java.util.Comparator;
import java.util.List;

/** Choose which online player receives the gift. (Offline players: /storegift.) */
public final class GiftSelectMenu extends Menu {
    private final String categoryId;
    private final String productId;
    private final int page;

    public GiftSelectMenu(JStorePlugin plugin, Player viewer, String categoryId, String productId, int page) {
        super(plugin, viewer);
        this.categoryId = categoryId;
        this.productId = productId;
        this.page = Math.max(1, page);
    }

    @Override
    public void show() {
        Spec spec = cfg().menus().get("gift");
        List<Integer> slots = spec.freeSlots();
        if (slots.isEmpty()) {
            plugin.getLogger().warning("menus.yml 'gift' has no usable content-slots.");
            return;
        }
        List<Player> players = Bukkit.getOnlinePlayers().stream()
                .filter(p -> !p.getUniqueId().equals(viewer.getUniqueId()))
                .map(p -> (Player) p)
                .sorted(Comparator.comparing(p -> p.getName().toLowerCase()))
                .toList();
        int pageSize = slots.size();
        int pages = Math.max(1, (players.size() + pageSize - 1) / pageSize);
        int current = Math.min(page, pages);
        Ph base = new Ph().put("page", current).put("pages", pages).put("total", players.size());
        create(spec, base.apply(spec.title()));

        int from = (current - 1) * pageSize;
        for (int i = 0; i < pageSize && from + i < players.size(); i++) {
            Player target = players.get(from + i);
            Ph ph = new Ph().put("player", target.getName());
            put(slots.get(i), Items.head(target, ph.apply(templateName(spec)), ph.apply(templateLore(spec))),
                    click -> go(new ConfirmMenu(plugin, viewer, categoryId, productId, target.getUniqueId(),
                            target.getName())));
        }

        if (current > 1) {
            putButton(spec, "previous-page", base,
                    click -> go(new GiftSelectMenu(plugin, viewer, categoryId, productId, current - 1)));
        }
        if (current < pages) {
            putButton(spec, "next-page", base,
                    click -> go(new GiftSelectMenu(plugin, viewer, categoryId, productId, current + 1)));
        }
        putButton(spec, "info", base, null);
        putButton(spec, "back", base, click -> go(new ConfirmMenu(plugin, viewer, categoryId, productId)));
        putButton(spec, "close", base, click -> close());
        open();
    }

    private static String templateName(Spec spec) {
        var item = spec.item("player");
        return item == null || item.name().isEmpty() ? "&e{player}" : item.name();
    }

    private static List<String> templateLore(Spec spec) {
        var item = spec.item("player");
        return item == null ? List.of("&aClick to gift to {player}") : item.lore();
    }
}

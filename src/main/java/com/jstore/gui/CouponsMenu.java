package com.jstore.gui;

import com.jstore.JStorePlugin;
import com.jstore.config.MenuSettings.Spec;
import com.jstore.model.Coupon;
import com.jstore.util.Ph;
import com.jstore.util.Text;
import org.bukkit.Material;
import org.bukkit.entity.Player;

import java.util.List;
import java.util.Map;

/** Coupon list for staff. Clicking a coupon enables or disables it; create and delete use /storeadmin coupon. */
public final class CouponsMenu extends Menu {
    private final int page;

    public CouponsMenu(JStorePlugin plugin, Player viewer, int page) {
        super(plugin, viewer);
        this.page = Math.max(1, page);
    }

    @Override
    public void show() {
        if (!viewer.hasPermission("jstore.coupon")) {
            msg().send(viewer, "no-permission");
            return;
        }
        plugin.coupons().listCoupons(500).whenComplete((coupons, error) -> plugin.sync(() -> {
            if (error != null) {
                plugin.databaseError(viewer, error);
                return;
            }
            render(coupons);
        }));
    }

    private void render(List<Coupon> coupons) {
        Spec spec = cfg().menus().get("admin-coupons");
        List<Integer> slots = spec.freeSlots();
        if (slots.isEmpty()) {
            plugin.getLogger().warning("menus.yml 'admin-coupons' has no usable content-slots.");
            return;
        }
        int pageSize = slots.size();
        int pages = Math.max(1, (coupons.size() + pageSize - 1) / pageSize);
        int current = Math.min(page, pages);
        Ph base = new Ph().put("page", current).put("pages", pages).put("total", coupons.size());
        create(spec, base.apply(spec.title()));

        int from = (current - 1) * pageSize;
        for (int i = 0; i < pageSize && from + i < coupons.size(); i++) {
            Coupon coupon = coupons.get(from + i);
            Ph ph = new Ph()
                    .put("code", coupon.code())
                    .put("type", coupon.type().name())
                    .put("value", plugin.couponService().describe(coupon))
                    .put("uses", coupon.uses())
                    .put("max_uses", coupon.maxUses() == 0 ? "unlimited" : String.valueOf(coupon.maxUses()))
                    .put("per_player", coupon.perPlayer() == 0 ? "unlimited" : String.valueOf(coupon.perPlayer()))
                    .put("expires", coupon.expiresAt() == null ? "never" : Text.time(coupon.expiresAt()))
                    .put("creator", coupon.creatorName() == null ? "-" : coupon.creatorName())
                    .put("limit_to", coupon.productRef() != null ? coupon.productRef()
                            : (coupon.categoryId() != null ? coupon.categoryId() : "everything"))
                    .put("state", msg().text(coupon.enabled() ? "gui-state-enabled" : "gui-state-disabled", null));
            put(slots.get(i), Items.fromTemplate(spec.item("coupon"), Material.PAPER, ph, Map.of()),
                    click -> toggle(coupon, current));
        }

        if (current > 1) {
            putButton(spec, "previous-page", base, click -> go(new CouponsMenu(plugin, viewer, current - 1)));
        }
        if (current < pages) {
            putButton(spec, "next-page", base, click -> go(new CouponsMenu(plugin, viewer, current + 1)));
        }
        putButton(spec, "back", base, click -> go(new AdminMenu(plugin, viewer)));
        putButton(spec, "close", base, click -> close());
        open();
    }

    private void toggle(Coupon coupon, int currentPage) {
        if (!viewer.hasPermission("jstore.coupon")) {
            msg().send(viewer, "no-permission");
            return;
        }
        boolean enable = !coupon.enabled();
        plugin.coupons().setCouponEnabled(coupon.code(), enable).whenComplete((ok, error) -> plugin.sync(() -> {
            if (error != null) {
                plugin.databaseError(viewer, error);
                return;
            }
            msg().send(viewer, enable ? "coupon-admin-enabled" : "coupon-admin-disabled", new Ph().put("code", coupon.code()));
            new CouponsMenu(plugin, viewer, currentPage).show();
        }));
    }
}

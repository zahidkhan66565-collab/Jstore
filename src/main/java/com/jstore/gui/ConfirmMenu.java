package com.jstore.gui;

import com.jstore.JStorePlugin;
import com.jstore.config.Configs;
import com.jstore.config.MenuSettings.Button;
import com.jstore.config.MenuSettings.Spec;
import com.jstore.config.Settings;
import com.jstore.model.Coupon;
import com.jstore.model.Product;
import com.jstore.service.OrderService.PayMethod;
import com.jstore.util.Ph;
import com.jstore.util.Pricing;
import com.jstore.util.Text;
import org.bukkit.entity.Player;

import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * "Do you really want to buy this?" screen. Confirming creates an order: with manual payment it stays PENDING until
 * staff approve it, with the wallet it is paid at once. Nothing is delivered before that.
 */
public final class ConfirmMenu extends Menu {
    private final String categoryId;
    private final String productId;
    private final UUID recipientUuid;
    private final String recipientName;
    private boolean used;

    /** @param recipientUuid null (or the viewer) for a normal purchase, another player for a gift */
    public ConfirmMenu(JStorePlugin plugin, Player viewer, String categoryId, String productId, UUID recipientUuid,
                       String recipientName) {
        super(plugin, viewer);
        this.categoryId = categoryId;
        this.productId = productId;
        this.recipientUuid = recipientUuid == null ? viewer.getUniqueId() : recipientUuid;
        this.recipientName = recipientUuid == null ? viewer.getName() : recipientName;
    }

    public ConfirmMenu(JStorePlugin plugin, Player viewer, String categoryId, String productId) {
        this(plugin, viewer, categoryId, productId, null, null);
    }

    private boolean isGift() {
        return !recipientUuid.equals(viewer.getUniqueId());
    }

    @Override
    public void show() {
        Configs cfg = cfg();
        Settings settings = cfg.settings();
        Product product = cfg.catalog().find(categoryId, productId);
        if (product == null || !product.enabled()) {
            msg().send(viewer, "invalid-product");
            return;
        }
        Spec spec = cfg.menus().get("confirm");

        Coupon coupon = settings.couponsEnabled() ? plugin.couponService().active(viewer.getUniqueId()) : null;
        Pricing.Quote quote = Pricing.quote(product, coupon, System.currentTimeMillis());
        Long cents = plugin.walletService().cached(viewer.getUniqueId());
        Ph ph = Items.productPh(product, settings)
                .put("product", Text.strip(product.name()))
                .put("price", settings.money(quote.total()))
                .put("discount", settings.money(quote.discount()))
                .put("coupon", coupon == null ? "-" : coupon.code())
                .put("recipient", recipientName)
                .put("gift", isGift() ? "yes" : "no")
                .put("wallet", cents == null ? "-" : plugin.walletService().format(cents));

        List<String> couponNote = List.of();
        if (coupon != null) {
            couponNote = quote.problem() == null
                    ? msg().lines("gui-coupon-active", ph)
                    : msg().lines("gui-coupon-problem", ph.put("problem", quote.problem()));
        }
        List<String> giftNote = isGift() ? msg().lines("gui-gift-note", ph) : List.of();
        Map<String, List<String>> multi = Map.of(
                "description", product.description(),
                "coupon_note", couponNote,
                "gift_note", giftNote);

        create(spec, ph.apply(spec.title()));
        Button display = spec.button("product-display");
        if (display != null && display.enabled()) {
            put(display.slot(), Items.fromTemplate(display, product.material(), ph, multi), null);
        }
        putButton(spec, "confirm", ph, click -> buy(PayMethod.MANUAL));
        if (settings.walletEnabled()) {
            putButton(spec, "pay-wallet", ph, click -> buy(PayMethod.WALLET));
        }
        if (!isGift() && settings.giftsEnabled() && product.giftable() && viewer.hasPermission("jstore.gift")) {
            putButton(spec, "gift", ph, click -> go(new GiftSelectMenu(plugin, viewer, categoryId, productId, 1)));
        }
        putButton(spec, "cancel", ph, click -> go(new CategoryMenu(plugin, viewer, categoryId, 1)));
        open();
    }

    private void buy(PayMethod method) {
        if (used) {
            return;
        }
        used = true;
        close();
        plugin.orderService().createOrder(viewer, categoryId, productId, recipientUuid, recipientName, method);
    }
}

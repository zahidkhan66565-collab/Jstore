package com.jstore.service;

import com.jstore.JStorePlugin;
import com.jstore.config.Configs;
import com.jstore.database.CouponInfo;
import com.jstore.model.Coupon;
import com.jstore.model.CouponType;
import com.jstore.util.Money;
import com.jstore.util.Ph;
import org.bukkit.entity.Player;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import java.util.regex.Pattern;

/** The coupon each player has "armed" with /storecoupon. It is used by their next purchase, then forgotten. */
public final class CouponService {
    public static final Pattern CODE = Pattern.compile("[A-Za-z0-9_\\-]{2,32}");

    private final JStorePlugin plugin;
    private final Map<UUID, Coupon> active = new HashMap<>();

    public CouponService(JStorePlugin plugin) {
        this.plugin = plugin;
    }

    public Coupon active(UUID player) {
        return active.get(player);
    }

    public void clear(UUID player) {
        active.remove(player);
    }

    public String describe(Coupon coupon) {
        Configs cfg = plugin.configs();
        return coupon.type() == CouponType.PERCENT
                ? Money.plain(coupon.value()) + "%"
                : cfg.settings().money(coupon.value());
    }

    /** Looks the code up and arms it for the player. Main thread only. */
    public void apply(Player player, String rawCode) {
        Configs cfg = plugin.configs();
        if (!cfg.settings().couponsEnabled()) {
            cfg.messages().send(player, "coupons-disabled");
            return;
        }
        if (!CODE.matcher(rawCode).matches()) {
            cfg.messages().send(player, "coupon-not-found");
            return;
        }
        plugin.coupons().getCoupon(rawCode, player.getUniqueId()).whenComplete((info, error) -> plugin.sync(() -> {
            if (error != null) {
                plugin.databaseError(player, error);
                return;
            }
            onLookup(player, info);
        }));
    }

    private void onLookup(Player player, CouponInfo info) {
        Configs cfg = plugin.configs();
        if (info == null) {
            cfg.messages().send(player, "coupon-not-found");
            return;
        }
        Coupon coupon = info.coupon();
        String problem = coupon.problem(System.currentTimeMillis());
        if (problem == null && coupon.perPlayer() > 0 && info.playerUses() >= coupon.perPlayer()) {
            problem = "player-limit";
        }
        if (problem != null) {
            cfg.messages().send(player, "coupon-" + problem);
            return;
        }
        active.put(player.getUniqueId(), coupon);
        cfg.messages().send(player, "coupon-applied", new Ph().put("code", coupon.code())
                .put("discount", describe(coupon)));
    }
}

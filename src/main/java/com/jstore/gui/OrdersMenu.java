package com.jstore.gui;

import com.jstore.JStorePlugin;
import com.jstore.config.Configs;
import com.jstore.config.MenuSettings.Spec;
import com.jstore.config.Settings;
import com.jstore.database.OrderPage;
import com.jstore.database.OrderQuery;
import com.jstore.model.DeliveryStatus;
import com.jstore.model.Order;
import com.jstore.model.OrderKind;
import com.jstore.model.OrderStatus;
import com.jstore.service.Actor;
import com.jstore.service.Actors;
import com.jstore.service.OrderService;
import com.jstore.util.Ph;
import com.jstore.util.Placeholders;
import org.bukkit.Material;
import org.bukkit.entity.Player;
import org.bukkit.event.inventory.ClickType;
import org.bukkit.inventory.ItemStack;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.function.Consumer;

/**
 * Order list. PLAYER mode shows the viewer's own orders (as buyer or recipient) and lets them cancel a pending
 * order. ADMIN mode shows everybody's orders and lets staff approve, reject, retry and refund.
 */
public final class OrdersMenu extends Menu {
    public enum Mode { PLAYER, ADMIN }

    private final Mode mode;
    private final OrderStatus filter;
    private final int page;

    public OrdersMenu(JStorePlugin plugin, Player viewer, Mode mode, OrderStatus filter, int page) {
        super(plugin, viewer);
        this.mode = mode;
        this.filter = filter;
        this.page = Math.max(1, page);
    }

    private String key() {
        return mode == Mode.PLAYER ? "orders" : "admin-orders";
    }

    @Override
    public void show() {
        if (mode == Mode.ADMIN && !viewer.hasPermission("jstore.orders")) {
            msg().send(viewer, "no-permission");
            return;
        }
        Spec spec = cfg().menus().get(key());
        List<Integer> slots = spec.freeSlots();
        if (slots.isEmpty()) {
            plugin.getLogger().warning("menus.yml '" + key() + "' has no usable content-slots; cannot show orders.");
            return;
        }
        int pageSize = slots.size();
        UUID owner = mode == Mode.PLAYER ? viewer.getUniqueId() : null;
        plugin.repository().list(new OrderQuery(owner, filter, pageSize, (page - 1) * pageSize))
                .whenComplete((result, error) -> plugin.sync(() -> {
                    if (error != null) {
                        plugin.databaseError(viewer, error);
                        return;
                    }
                    render(spec, slots, pageSize, result);
                }));
    }

    private void render(Spec spec, List<Integer> slots, int pageSize, OrderPage result) {
        int pages = Math.max(1, (result.total() + pageSize - 1) / pageSize);
        if (page > pages) {
            go(new OrdersMenu(plugin, viewer, mode, filter, pages));
            return;
        }
        Configs cfg = cfg();
        Ph base = new Ph()
                .put("page", page)
                .put("pages", pages)
                .put("total", result.total())
                .put("filter", filter == null ? "ALL" : filter.name());
        create(spec, base.apply(spec.title()));

        List<Order> orders = result.orders();
        for (int i = 0; i < orders.size() && i < slots.size(); i++) {
            Order order = orders.get(i);
            Consumer<ClickType> action = click -> handleClick(order, click);
            put(slots.get(i), orderItem(spec, order, cfg.settings()), action);
        }

        if (page > 1) {
            putButton(spec, "previous-page", base, click -> go(new OrdersMenu(plugin, viewer, mode, filter, page - 1)));
        }
        if (page < pages) {
            putButton(spec, "next-page", base, click -> go(new OrdersMenu(plugin, viewer, mode, filter, page + 1)));
        }
        putButton(spec, "back", base, click -> {
            if (mode == Mode.ADMIN) {
                go(new AdminMenu(plugin, viewer));
            } else {
                go(new MainMenu(plugin, viewer));
            }
        });
        putButton(spec, "close", base, click -> close());
        open();
    }

    private boolean refundable(Order order) {
        return order.kind() == OrderKind.PURCHASE
                && (order.status() == OrderStatus.FAILED
                || (order.status() == OrderStatus.APPROVED && order.deliveryStatus() == DeliveryStatus.DELIVERED));
    }

    private ItemStack orderItem(Spec spec, Order order, Settings settings) {
        Ph ph = Placeholders.order(order, settings);
        List<String> hints = new ArrayList<>();
        if (mode == Mode.ADMIN) {
            boolean shift = settings.adminRequireShift();
            Ph clicks = new Ph()
                    .put("approve_click", msg().text(shift ? "gui-click-shift-left" : "gui-click-left", null))
                    .put("reject_click", msg().text(shift ? "gui-click-shift-right" : "gui-click-right", null));
            if (order.status() == OrderStatus.PENDING) {
                hints.addAll(msg().lines("gui-hint-approve", clicks));
                hints.addAll(msg().lines("gui-hint-reject", clicks));
            } else if (order.status() == OrderStatus.FAILED) {
                hints.addAll(msg().lines("gui-hint-retry", clicks));
                hints.addAll(msg().lines("gui-hint-refund", clicks));
            } else if (refundable(order)) {
                hints.addAll(msg().lines("gui-hint-refund", clicks));
            }
        } else if (order.status() == OrderStatus.PENDING && OrderService.isOwner(order, viewer)) {
            if (order.paymentReference() == null) {
                hints.addAll(msg().lines("gui-hint-pay", ph));
            }
            hints.addAll(msg().lines("gui-hint-cancel", ph));
        }
        return Items.fromTemplate(spec.item(order.status().name().toLowerCase(Locale.ROOT)),
                Material.PAPER, ph, Map.of("actions", hints));
    }

    private void handleClick(Order order, ClickType click) {
        Runnable refresh = () -> new OrdersMenu(plugin, viewer, mode, filter, page).show();
        OrderService service = plugin.orderService();
        if (mode == Mode.PLAYER) {
            if (click == ClickType.SHIFT_RIGHT && order.status() == OrderStatus.PENDING
                    && OrderService.isOwner(order, viewer)) {
                service.cancel(viewer, order.id(), refresh);
            }
            return;
        }

        boolean shift = cfg().settings().adminRequireShift();
        boolean primary = shift ? click == ClickType.SHIFT_LEFT : click == ClickType.LEFT;
        boolean secondary = shift ? click == ClickType.SHIFT_RIGHT : click == ClickType.RIGHT;
        if (!primary && !secondary) {
            return;
        }
        Actor actor = Actors.of(plugin, viewer);
        switch (order.status()) {
            case PENDING -> {
                if (primary) {
                    if (viewer.hasPermission("jstore.approve")) {
                        service.approve(actor, order.id(), refresh);
                    } else {
                        msg().send(viewer, "no-permission");
                    }
                } else if (viewer.hasPermission("jstore.reject")) {
                    service.reject(actor, order.id(), null, refresh);
                } else {
                    msg().send(viewer, "no-permission");
                }
            }
            case FAILED -> {
                if (primary) {
                    if (viewer.hasPermission("jstore.approve")) {
                        service.retry(actor, order.id(), refresh);
                    } else {
                        msg().send(viewer, "no-permission");
                    }
                } else {
                    refund(service, actor, order, refresh);
                }
            }
            case APPROVED -> {
                if (secondary && refundable(order)) {
                    refund(service, actor, order, refresh);
                }
            }
            default -> {
                // Rejected, expired, cancelled and refunded orders have no actions.
            }
        }
    }

    private void refund(OrderService service, Actor actor, Order order, Runnable refresh) {
        if (viewer.hasPermission("jstore.refund")) {
            service.refund(actor, order.id(), false, refresh);
        } else {
            msg().send(viewer, "no-permission");
        }
    }
}

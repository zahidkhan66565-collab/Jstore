package com.jstore.command;

import com.jstore.JStorePlugin;
import com.jstore.config.ConfigManager;
import com.jstore.config.Configs;
import com.jstore.config.Messages;
import com.jstore.database.OrderQuery;
import com.jstore.gui.AdminMenu;
import com.jstore.model.Category;
import com.jstore.model.Coupon;
import com.jstore.model.CouponType;
import com.jstore.model.Order;
import com.jstore.model.Product;
import com.jstore.model.Subscription;
import com.jstore.service.Actor;
import com.jstore.service.Actors;
import com.jstore.service.CouponService;
import com.jstore.service.PlayerLookup;
import com.jstore.util.Durations;
import com.jstore.util.Money;
import com.jstore.util.Ph;
import com.jstore.util.Placeholders;
import com.jstore.util.Pricing;
import com.jstore.util.Text;
import org.bukkit.Bukkit;
import org.bukkit.command.Command;
import org.bukkit.command.CommandSender;
import org.bukkit.command.TabExecutor;
import org.bukkit.entity.Player;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;

/** /storeadmin: orders, products, coupons, wallets and subscriptions. Every sub-command has its own permission. */
public final class StoreAdminCommand implements TabExecutor {
    private static final List<String> ADMIN_PERMISSIONS = List.of(
            "jstore.admin", "jstore.approve", "jstore.reject", "jstore.add", "jstore.reload", "jstore.orders",
            "jstore.coupon", "jstore.refund", "jstore.wallet");
    private static final Runnable NOTHING = () -> { };

    private final JStorePlugin plugin;

    public StoreAdminCommand(JStorePlugin plugin) {
        this.plugin = plugin;
    }

    static boolean hasAnyAdminPermission(CommandSender sender) {
        for (String permission : ADMIN_PERMISSIONS) {
            if (sender.hasPermission(permission)) {
                return true;
            }
        }
        return false;
    }

    private Messages messages() {
        return plugin.configs().messages();
    }

    @Override
    public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        if (!hasAnyAdminPermission(sender)) {
            messages().send(sender, "no-permission");
            return true;
        }
        if (args.length == 0) {
            if (sender instanceof Player player) {
                if (player.hasPermission("jstore.admin")) {
                    new AdminMenu(plugin, player).show();
                } else {
                    messages().send(sender, "no-permission");
                }
            } else {
                messages().send(sender, "help-admin");
            }
            return true;
        }
        Actor actor = Actors.of(plugin, sender);
        String[] rest = Arrays.copyOfRange(args, 1, args.length);
        switch (args[0].toLowerCase(Locale.ROOT)) {
            case "approve" -> orderAction(sender, actor, rest, "jstore.approve", "approve");
            case "reject" -> orderAction(sender, actor, rest, "jstore.reject", "reject");
            case "retry" -> orderAction(sender, actor, rest, "jstore.approve", "retry");
            case "refund" -> orderAction(sender, actor, rest, "jstore.refund", "refund");
            case "info" -> orderAction(sender, actor, rest, "jstore.orders", "info");
            case "history" -> history(sender, rest);
            case "subs" -> subscriptions(sender, rest);
            case "add" -> add(sender, rest);
            case "setprice" -> setPrice(sender, rest);
            case "setsale" -> setSale(sender, rest);
            case "enable" -> setEnabled(sender, rest, true);
            case "disable" -> setEnabled(sender, rest, false);
            case "coupon" -> coupon(sender, actor, rest);
            case "wallet" -> wallet(sender, rest);
            case "help" -> messages().send(sender, "help-admin");
            default -> messages().send(sender, "unknown-subcommand");
        }
        return true;
    }

    private boolean denied(CommandSender sender, String permission) {
        if (sender.hasPermission(permission)) {
            return false;
        }
        messages().send(sender, "no-permission");
        return true;
    }

    private static Integer parseId(String text) {
        try {
            int id = Integer.parseInt(text);
            return id > 0 ? id : null;
        } catch (NumberFormatException e) {
            return null;
        }
    }

    // ------------------------------------------------------------------ orders

    private void orderAction(CommandSender sender, Actor actor, String[] args, String permission, String action) {
        Messages messages = messages();
        if (denied(sender, permission)) {
            return;
        }
        if (args.length < 1) {
            messages.send(sender, "usage-" + action);
            return;
        }
        Integer id = parseId(args[0]);
        if (id == null) {
            messages.send(sender, "invalid-order-id");
            return;
        }
        switch (action) {
            case "approve" -> plugin.orderService().approve(actor, id, NOTHING);
            case "reject" -> plugin.orderService().reject(actor, id,
                    args.length > 1 ? String.join(" ", Arrays.copyOfRange(args, 1, args.length)) : null, NOTHING);
            case "retry" -> plugin.orderService().retry(actor, id, NOTHING);
            case "refund" -> plugin.orderService().refund(actor, id,
                    args.length > 1 && args[1].equalsIgnoreCase("wallet"), NOTHING);
            default -> plugin.repository().find(id).whenComplete((order, error) -> plugin.sync(() -> {
                if (error != null) {
                    plugin.databaseError(sender, error);
                } else if (order.isEmpty()) {
                    plugin.configs().messages().send(sender, "order-not-found");
                } else {
                    Configs cfg = plugin.configs();
                    cfg.messages().send(sender, "order-info", Placeholders.order(order.get(), cfg.settings()));
                }
            }));
        }
    }

    private void history(CommandSender sender, String[] args) {
        if (denied(sender, "jstore.orders")) {
            return;
        }
        if (args.length != 1 || !PlayerLookup.validName(args[0])) {
            messages().send(sender, "usage-history");
            return;
        }
        plugin.repository().list(new OrderQuery(null, args[0], null, 25, 0))
                .whenComplete((page, error) -> plugin.sync(() -> {
                    if (error != null) {
                        plugin.databaseError(sender, error);
                        return;
                    }
                    Configs cfg = plugin.configs();
                    if (page.orders().isEmpty()) {
                        cfg.messages().send(sender, "orders-empty");
                        return;
                    }
                    cfg.messages().send(sender, "orders-header", new Ph().put("total", page.total())
                            .put("shown", page.orders().size()));
                    for (Order order : page.orders()) {
                        cfg.messages().send(sender, "order-line", Placeholders.order(order, cfg.settings()));
                    }
                }));
    }

    private void subscriptions(CommandSender sender, String[] args) {
        if (denied(sender, "jstore.orders")) {
            return;
        }
        String name = args.length >= 1 ? args[0] : null;
        if (name != null && !PlayerLookup.validName(name)) {
            messages().send(sender, "usage-subs");
            return;
        }
        plugin.repository().listSubscriptions(name, 20).whenComplete((list, error) -> plugin.sync(() -> {
            if (error != null) {
                plugin.databaseError(sender, error);
                return;
            }
            Messages m = plugin.configs().messages();
            if (list.isEmpty()) {
                m.send(sender, "subs-empty");
                return;
            }
            for (Subscription sub : list) {
                m.send(sender, "subscription-line", new Ph().put("id", sub.id()).put("player", sub.recipientName())
                        .put("product", sub.productName()).put("expires", Text.time(sub.expiresAt()))
                        .put("status", sub.status()));
            }
        }));
    }

    // ------------------------------------------------------------------ products

    private void add(CommandSender sender, String[] args) {
        Messages messages = messages();
        if (denied(sender, "jstore.add")) {
            return;
        }
        if (args.length < 2 || args.length > 3) {
            messages.send(sender, "usage-add");
            return;
        }
        double price = 0;
        if (args.length == 3) {
            Double parsed = parseAmount(args[2]);
            if (parsed == null) {
                messages.send(sender, "invalid-number");
                return;
            }
            price = parsed;
        }
        Ph ph = new Ph().put("category", args[0]).put("product", args[1]);
        ConfigManager.AddResult result = plugin.configManager().addProduct(args[0], args[1], price);
        switch (result) {
            case CREATED -> messages.send(sender, "product-added", ph);
            case CATEGORY_CREATED -> {
                messages.send(sender, "product-category-created", ph);
                messages.send(sender, "product-added", ph);
            }
            case EXISTS -> messages.send(sender, "product-exists", ph);
            case INVALID_ID -> messages.send(sender, "product-invalid-id");
        }
    }

    private void setPrice(CommandSender sender, String[] args) {
        Messages messages = messages();
        if (denied(sender, "jstore.add")) {
            return;
        }
        if (args.length != 3) {
            messages.send(sender, "usage-setprice");
            return;
        }
        Double price = parseAmount(args[2]);
        if (price == null || price <= 0) {
            messages.send(sender, "invalid-number");
            return;
        }
        Ph ph = new Ph().put("category", args[0]).put("product", args[1])
                .put("price", plugin.configs().settings().money(price));
        ConfigManager.EditResult result = plugin.configManager().setPrice(args[0], args[1], price);
        switch (result) {
            case OK -> messages.send(sender, "product-price-set", ph);
            case INVALID -> messages.send(sender, "invalid-number");
            default -> messages.send(sender, "product-not-found", ph);
        }
    }

    private void setSale(CommandSender sender, String[] args) {
        Messages messages = messages();
        if (denied(sender, "jstore.add")) {
            return;
        }
        if (args.length != 3) {
            messages.send(sender, "usage-setsale");
            return;
        }
        double sale = 0;
        if (!args[2].equalsIgnoreCase("off")) {
            Double parsed = parseAmount(args[2]);
            if (parsed == null || parsed <= 0) {
                messages.send(sender, "invalid-number");
                return;
            }
            sale = parsed;
        }
        Ph ph = new Ph().put("category", args[0]).put("product", args[1])
                .put("price", plugin.configs().settings().money(sale));
        ConfigManager.EditResult result = plugin.configManager().setSalePrice(args[0], args[1], sale);
        switch (result) {
            case OK -> messages.send(sender, sale > 0 ? "product-sale-set" : "product-sale-removed", ph);
            case INVALID -> messages.send(sender, "product-sale-invalid");
            default -> messages.send(sender, "product-not-found", ph);
        }
    }

    private void setEnabled(CommandSender sender, String[] args, boolean enabled) {
        Messages messages = messages();
        if (denied(sender, "jstore.add")) {
            return;
        }
        if (args.length != 2) {
            messages.send(sender, enabled ? "usage-enable" : "usage-disable");
            return;
        }
        Ph ph = new Ph().put("category", args[0]).put("product", args[1]);
        ConfigManager.EditResult result = plugin.configManager().setEnabled(args[0], args[1], enabled);
        switch (result) {
            case OK -> messages.send(sender, enabled ? "product-enabled" : "product-disabled", ph);
            case CANNOT_ENABLE -> messages.send(sender, "product-cannot-enable", ph);
            default -> messages.send(sender, "product-not-found", ph);
        }
    }

    private static Double parseAmount(String text) {
        try {
            double value = Double.parseDouble(text);
            if (Double.isNaN(value) || Double.isInfinite(value) || value < 0 || value > 1_000_000_000d) {
                return null;
            }
            return value;
        } catch (NumberFormatException e) {
            return null;
        }
    }

    // ------------------------------------------------------------------ coupons

    private void coupon(CommandSender sender, Actor actor, String[] args) {
        Messages messages = messages();
        if (denied(sender, "jstore.coupon")) {
            return;
        }
        if (args.length == 0) {
            messages.send(sender, "usage-coupon-admin");
            return;
        }
        switch (args[0].toLowerCase(Locale.ROOT)) {
            case "create" -> couponCreate(sender, actor, args);
            case "list" -> plugin.coupons().listCoupons(25).whenComplete((list, error) -> plugin.sync(() -> {
                if (error != null) {
                    plugin.databaseError(sender, error);
                    return;
                }
                Messages m = plugin.configs().messages();
                if (list.isEmpty()) {
                    m.send(sender, "coupon-list-empty");
                    return;
                }
                for (Coupon coupon : list) {
                    m.send(sender, "coupon-line", couponPh(coupon));
                }
            }));
            case "info" -> {
                if (args.length != 2) {
                    messages.send(sender, "usage-coupon-admin");
                    return;
                }
                plugin.coupons().getCoupon(args[1], null).thenCombine(plugin.coupons().couponReport(args[1]),
                        (info, report) -> new Object[]{info, report}).whenComplete((data, error) -> plugin.sync(() -> {
                    if (error != null) {
                        plugin.databaseError(sender, error);
                        return;
                    }
                    Object[] pair = data;
                    var info = (com.jstore.database.CouponInfo) pair[0];
                    var report = (com.jstore.database.CouponReport) pair[1];
                    if (info == null) {
                        plugin.configs().messages().send(sender, "coupon-not-found");
                        return;
                    }
                    Coupon c = info.coupon();
                    double commission = Pricing.round2(report.sales() * c.commissionPercent() / 100.0);
                    plugin.configs().messages().send(sender, "coupon-info", couponPh(c)
                            .put("orders", report.orders())
                            .put("sales", plugin.configs().settings().money(report.sales()))
                            .put("commission_due", plugin.configs().settings().money(commission)));
                }));
            }
            case "delete" -> couponSimple(sender, args, "delete");
            case "enable" -> couponSimple(sender, args, "enable");
            case "disable" -> couponSimple(sender, args, "disable");
            default -> messages.send(sender, "usage-coupon-admin");
        }
    }

    private Ph couponPh(Coupon coupon) {
        return new Ph()
                .put("code", coupon.code())
                .put("type", coupon.type().name())
                .put("value", plugin.couponService().describe(coupon))
                .put("uses", coupon.uses())
                .put("max_uses", coupon.maxUses() == 0 ? "unlimited" : String.valueOf(coupon.maxUses()))
                .put("per_player", coupon.perPlayer() == 0 ? "unlimited" : String.valueOf(coupon.perPlayer()))
                .put("expires", coupon.expiresAt() == null ? "never" : Text.time(coupon.expiresAt()))
                .put("creator", coupon.creatorName() == null ? "-" : coupon.creatorName())
                .put("commission", Money.plain(coupon.commissionPercent()) + "%")
                .put("limit_to", coupon.productRef() != null ? coupon.productRef()
                        : (coupon.categoryId() != null ? coupon.categoryId() : "everything"))
                .put("state", messages().text(coupon.enabled() ? "gui-state-enabled" : "gui-state-disabled", null));
    }

    private void couponSimple(CommandSender sender, String[] args, String what) {
        if (args.length != 2) {
            messages().send(sender, "usage-coupon-admin");
            return;
        }
        var future = what.equals("delete") ? plugin.coupons().deleteCoupon(args[1])
                : plugin.coupons().setCouponEnabled(args[1], what.equals("enable"));
        future.whenComplete((ok, error) -> plugin.sync(() -> {
            if (error != null) {
                plugin.databaseError(sender, error);
                return;
            }
            Messages m = plugin.configs().messages();
            if (!Boolean.TRUE.equals(ok)) {
                m.send(sender, "coupon-not-found");
                return;
            }
            m.send(sender, "coupon-admin-" + (what.equals("delete") ? "deleted" : what + "d"), new Ph().put("code",
                    args[1].toUpperCase(Locale.ROOT)));
        }));
    }

    /** /storeadmin coupon create CODE percent|fixed VALUE [uses=N] [per-player=N] [expires=7d] ... */
    private void couponCreate(CommandSender sender, Actor actor, String[] args) {
        Messages messages = messages();
        if (args.length < 4 || !CouponService.CODE.matcher(args[1]).matches()) {
            messages.send(sender, "usage-coupon-create");
            return;
        }
        CouponType type;
        try {
            type = CouponType.valueOf(args[2].toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException e) {
            messages.send(sender, "usage-coupon-create");
            return;
        }
        Double value = parseAmount(args[3]);
        if (value == null || value <= 0 || (type == CouponType.PERCENT && value > 100)) {
            messages.send(sender, "invalid-number");
            return;
        }
        int uses = 0;
        int perPlayer = 0;
        Long expires = null;
        String category = null;
        String product = null;
        String creator = null;
        double commission = 0;
        for (int i = 4; i < args.length; i++) {
            int eq = args[i].indexOf('=');
            if (eq <= 0) {
                messages.send(sender, "usage-coupon-create");
                return;
            }
            String key = args[i].substring(0, eq).toLowerCase(Locale.ROOT);
            String val = args[i].substring(eq + 1);
            try {
                switch (key) {
                    case "uses" -> uses = Math.max(0, Integer.parseInt(val));
                    case "per-player" -> perPlayer = Math.max(0, Integer.parseInt(val));
                    case "expires" -> {
                        long seconds = Durations.parseSeconds(val);
                        if (seconds < 0) {
                            throw new NumberFormatException(val);
                        }
                        expires = seconds == 0 ? null : System.currentTimeMillis() + seconds * 1000L;
                    }
                    case "category" -> category = val;
                    case "product" -> product = val;
                    case "creator" -> creator = val;
                    case "commission" -> commission = Math.max(0, Math.min(100, Double.parseDouble(val)));
                    default -> {
                        messages.send(sender, "usage-coupon-create");
                        return;
                    }
                }
            } catch (NumberFormatException e) {
                messages.send(sender, "invalid-number");
                return;
            }
        }
        if (category != null && plugin.configs().catalog().category(category) == null) {
            messages.send(sender, "invalid-product");
            return;
        }
        if (product != null) {
            String[] parts = product.split("/");
            if (parts.length != 2 || plugin.configs().catalog().find(parts[0], parts[1]) == null) {
                messages.send(sender, "invalid-product");
                return;
            }
        }
        Coupon coupon = new Coupon(args[1].toUpperCase(Locale.ROOT), type, value, uses, 0, perPlayer, expires,
                category, product, true, actor.name(), System.currentTimeMillis(), creator, commission);
        plugin.coupons().createCoupon(coupon).whenComplete((created, error) -> plugin.sync(() -> {
            if (error != null) {
                plugin.databaseError(sender, error);
                return;
            }
            Messages m = plugin.configs().messages();
            m.send(sender, Boolean.TRUE.equals(created) ? "coupon-created" : "coupon-exists", couponPh(coupon));
        }));
    }

    // ------------------------------------------------------------------ wallet

    /** /storeadmin wallet &lt;player&gt; give|take|balance [amount] */
    private void wallet(CommandSender sender, String[] args) {
        Messages messages = messages();
        if (denied(sender, "jstore.wallet")) {
            return;
        }
        if (args.length < 2) {
            messages.send(sender, "usage-wallet-admin");
            return;
        }
        PlayerLookup.Found target = PlayerLookup.find(args[0]);
        if (target == null) {
            messages.send(sender, "player-not-found", new Ph().put("player", args[0]));
            return;
        }
        String action = args[1].toLowerCase(Locale.ROOT);
        Ph ph = new Ph().put("player", target.name());
        if (action.equals("balance")) {
            plugin.wallets().balance(target.uuid()).whenComplete((cents, error) -> plugin.sync(() -> {
                if (error != null) {
                    plugin.databaseError(sender, error);
                    return;
                }
                plugin.configs().messages().send(sender, "wallet-admin-balance",
                        ph.put("balance", plugin.walletService().format(cents)));
            }));
            return;
        }
        if ((!action.equals("give") && !action.equals("take")) || args.length != 3) {
            messages.send(sender, "usage-wallet-admin");
            return;
        }
        Double amount = parseAmount(args[2]);
        if (amount == null || amount <= 0) {
            messages.send(sender, "invalid-number");
            return;
        }
        long cents = Pricing.toCents(amount) * (action.equals("take") ? -1 : 1);
        plugin.wallets().adjust(target.uuid(), cents, "ADMIN", sender.getName())
                .whenComplete((result, error) -> plugin.sync(() -> {
                    if (error != null) {
                        plugin.databaseError(sender, error);
                        return;
                    }
                    Messages m = plugin.configs().messages();
                    ph.put("balance", plugin.walletService().format(result.balanceCents()));
                    if (!result.ok()) {
                        m.send(sender, "wallet-admin-insufficient", ph);
                        return;
                    }
                    plugin.getLogger().info("[Wallet] " + sender.getName() + " " + action + " " + amount + " for "
                            + target.name());
                    plugin.walletService().refresh(target.uuid());
                    m.send(sender, "wallet-admin-ok", ph);
                }));
    }

    // ------------------------------------------------------------------ tab completion

    @Override
    public List<String> onTabComplete(CommandSender sender, Command command, String alias, String[] args) {
        if (!hasAnyAdminPermission(sender)) {
            return List.of();
        }
        if (args.length == 1) {
            List<String> options = new ArrayList<>();
            if (sender.hasPermission("jstore.approve")) {
                options.addAll(List.of("approve", "retry"));
            }
            if (sender.hasPermission("jstore.reject")) {
                options.add("reject");
            }
            if (sender.hasPermission("jstore.refund")) {
                options.add("refund");
            }
            if (sender.hasPermission("jstore.orders")) {
                options.addAll(List.of("info", "history", "subs"));
            }
            if (sender.hasPermission("jstore.add")) {
                options.addAll(List.of("add", "setprice", "setsale", "enable", "disable"));
            }
            if (sender.hasPermission("jstore.coupon")) {
                options.add("coupon");
            }
            if (sender.hasPermission("jstore.wallet")) {
                options.add("wallet");
            }
            options.add("help");
            return JStoreCommand.filter(options, args[0]);
        }
        String sub = args[0].toLowerCase(Locale.ROOT);
        Configs cfg = plugin.configs();
        if (sub.equals("coupon") && sender.hasPermission("jstore.coupon")) {
            if (args.length == 2) {
                return JStoreCommand.filter(List.of("create", "list", "info", "delete", "enable", "disable"), args[1]);
            }
            if (args.length == 4 && args[1].equalsIgnoreCase("create")) {
                return JStoreCommand.filter(List.of("percent", "fixed"), args[3]);
            }
            return List.of();
        }
        if (sub.equals("wallet") && sender.hasPermission("jstore.wallet")) {
            if (args.length == 2) {
                List<String> names = new ArrayList<>();
                for (Player p : Bukkit.getOnlinePlayers()) {
                    names.add(p.getName());
                }
                return JStoreCommand.filter(names, args[1]);
            }
            return args.length == 3 ? JStoreCommand.filter(List.of("give", "take", "balance"), args[2]) : List.of();
        }
        if (sub.equals("refund") && args.length == 3 && sender.hasPermission("jstore.refund")) {
            return JStoreCommand.filter(List.of("wallet"), args[2]);
        }
        boolean productCommand = List.of("add", "setprice", "setsale", "enable", "disable").contains(sub);
        if (!productCommand || !sender.hasPermission("jstore.add")) {
            return List.of();
        }
        if (args.length == 2) {
            List<String> ids = new ArrayList<>();
            for (Category category : cfg.catalog().categories()) {
                ids.add(category.id());
            }
            return JStoreCommand.filter(ids, args[1]);
        }
        if (args.length == 3 && !sub.equals("add")) {
            Category category = cfg.catalog().category(args[1]);
            if (category == null) {
                return List.of();
            }
            List<String> ids = new ArrayList<>();
            for (Product product : category.products()) {
                ids.add(product.id());
            }
            return JStoreCommand.filter(ids, args[2]);
        }
        return List.of();
    }
}

package com.jstore.command;

import com.jstore.JStorePlugin;
import com.jstore.config.ConfigManager;
import com.jstore.config.Configs;
import com.jstore.config.Messages;
import com.jstore.gui.AdminMenu;
import com.jstore.model.Category;
import com.jstore.model.Product;
import com.jstore.util.Ph;
import com.jstore.util.Placeholders;
import org.bukkit.command.Command;
import org.bukkit.command.CommandSender;
import org.bukkit.command.TabExecutor;
import org.bukkit.entity.Player;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * /storeadmin                                   open the admin GUI (jstore.admin)
 * /storeadmin approve|reject|retry|info &lt;id&gt;
 * /storeadmin add &lt;category&gt; &lt;product&gt; [price]
 * /storeadmin setprice &lt;category&gt; &lt;product&gt; &lt;price&gt;
 * /storeadmin enable|disable &lt;category&gt; &lt;product&gt;
 */
public final class StoreAdminCommand implements TabExecutor {
    private static final List<String> ADMIN_PERMISSIONS = List.of(
            "jstore.admin", "jstore.approve", "jstore.reject", "jstore.add", "jstore.reload", "jstore.orders");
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

        switch (args[0].toLowerCase(Locale.ROOT)) {
            case "approve" -> orderAction(sender, args, "jstore.approve", "approve");
            case "reject" -> orderAction(sender, args, "jstore.reject", "reject");
            case "retry" -> orderAction(sender, args, "jstore.approve", "retry");
            case "info" -> orderAction(sender, args, "jstore.orders", "info");
            case "add" -> add(sender, args);
            case "setprice" -> setPrice(sender, args);
            case "enable" -> setEnabled(sender, args, true);
            case "disable" -> setEnabled(sender, args, false);
            case "help" -> messages().send(sender, "help-admin");
            default -> messages().send(sender, "unknown-subcommand");
        }
        return true;
    }

    // ------------------------------------------------------------------ orders

    private void orderAction(CommandSender sender, String[] args, String permission, String action) {
        Messages messages = messages();
        if (!sender.hasPermission(permission)) {
            messages.send(sender, "no-permission");
            return;
        }
        if (args.length != 2) {
            messages.send(sender, "usage-" + action);
            return;
        }
        int id;
        try {
            id = Integer.parseInt(args[1]);
        } catch (NumberFormatException e) {
            messages.send(sender, "invalid-order-id");
            return;
        }
        if (id <= 0) {
            messages.send(sender, "invalid-order-id");
            return;
        }
        switch (action) {
            case "approve" -> plugin.orderService().approve(sender, id, NOTHING);
            case "reject" -> plugin.orderService().reject(sender, id, NOTHING);
            case "retry" -> plugin.orderService().retry(sender, id, NOTHING);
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

    // ------------------------------------------------------------------ products

    private void add(CommandSender sender, String[] args) {
        Messages messages = messages();
        if (!sender.hasPermission("jstore.add")) {
            messages.send(sender, "no-permission");
            return;
        }
        if (args.length < 3 || args.length > 4) {
            messages.send(sender, "usage-add");
            return;
        }
        double price = 0;
        if (args.length == 4) {
            Double parsed = parsePrice(args[3]);
            if (parsed == null) {
                messages.send(sender, "invalid-number");
                return;
            }
            price = parsed;
        }
        Ph ph = new Ph().put("category", args[1]).put("product", args[2]);
        ConfigManager.AddResult result = plugin.configManager().addProduct(args[1], args[2], price);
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
        if (!sender.hasPermission("jstore.add")) {
            messages.send(sender, "no-permission");
            return;
        }
        if (args.length != 4) {
            messages.send(sender, "usage-setprice");
            return;
        }
        Double price = parsePrice(args[3]);
        if (price == null || price <= 0) {
            messages.send(sender, "invalid-number");
            return;
        }
        Ph ph = new Ph().put("category", args[1]).put("product", args[2])
                .put("price", plugin.configs().settings().money(price));
        ConfigManager.EditResult result = plugin.configManager().setPrice(args[1], args[2], price);
        switch (result) {
            case OK -> messages.send(sender, "product-price-set", ph);
            case INVALID -> messages.send(sender, "invalid-number");
            default -> messages.send(sender, "product-not-found", ph);
        }
    }

    private void setEnabled(CommandSender sender, String[] args, boolean enabled) {
        Messages messages = messages();
        if (!sender.hasPermission("jstore.add")) {
            messages.send(sender, "no-permission");
            return;
        }
        if (args.length != 3) {
            messages.send(sender, enabled ? "usage-enable" : "usage-disable");
            return;
        }
        Ph ph = new Ph().put("category", args[1]).put("product", args[2]);
        ConfigManager.EditResult result = plugin.configManager().setEnabled(args[1], args[2], enabled);
        switch (result) {
            case OK -> messages.send(sender, enabled ? "product-enabled" : "product-disabled", ph);
            case CANNOT_ENABLE -> messages.send(sender, "product-cannot-enable", ph);
            default -> messages.send(sender, "product-not-found", ph);
        }
    }

    private static Double parsePrice(String text) {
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

    // ------------------------------------------------------------------ tab completion

    @Override
    public List<String> onTabComplete(CommandSender sender, Command command, String alias, String[] args) {
        if (!hasAnyAdminPermission(sender)) {
            return List.of();
        }
        if (args.length == 1) {
            List<String> options = new ArrayList<>();
            if (sender.hasPermission("jstore.approve")) {
                options.add("approve");
                options.add("retry");
            }
            if (sender.hasPermission("jstore.reject")) {
                options.add("reject");
            }
            if (sender.hasPermission("jstore.orders")) {
                options.add("info");
            }
            if (sender.hasPermission("jstore.add")) {
                options.addAll(List.of("add", "setprice", "enable", "disable"));
            }
            options.add("help");
            return JStoreCommand.filter(options, args[0]);
        }
        if (!sender.hasPermission("jstore.add")) {
            return List.of();
        }
        String sub = args[0].toLowerCase(Locale.ROOT);
        boolean productCommand = sub.equals("add") || sub.equals("setprice") || sub.equals("enable")
                || sub.equals("disable");
        if (!productCommand) {
            return List.of();
        }
        Configs cfg = plugin.configs();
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

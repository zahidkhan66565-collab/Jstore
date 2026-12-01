package com.jstore.config;

import com.jstore.JStorePlugin;
import com.jstore.model.Catalog;
import com.jstore.model.Category;
import com.jstore.model.Product;
import com.jstore.util.Materials;
import org.bukkit.Material;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.InvalidConfigurationException;
import org.bukkit.configuration.file.FileConfiguration;
import org.bukkit.configuration.file.YamlConfiguration;

import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.logging.Level;
import java.util.regex.Pattern;

/** Loads, validates and (for products.yml) edits the configuration files. */
public final class ConfigManager {

    public record Loaded(Configs configs, List<String> warnings) {
    }

    public enum AddResult { CREATED, CATEGORY_CREATED, EXISTS, INVALID_ID }

    public enum EditResult { OK, NOT_FOUND, CANNOT_ENABLE, INVALID }

    private static final Pattern ID = Pattern.compile("[A-Za-z0-9_\\-]{1,32}");

    private final JStorePlugin plugin;
    private final Object lock = new Object();
    private YamlConfiguration productsYaml = new YamlConfiguration();

    public ConfigManager(JStorePlugin plugin) {
        this.plugin = plugin;
    }

    /** Reads every file into a new snapshot. Nothing is applied here, so a failure leaves the old config intact. */
    public Loaded load() throws ConfigException {
        List<String> warnings = new ArrayList<>();
        YamlConfiguration config = read("config.yml", true);
        YamlConfiguration messages = read("messages.yml", true);
        YamlConfiguration menus = read("menus.yml", true);
        YamlConfiguration products = read("products.yml", false);

        Settings settings = parseSettings(config, warnings);
        Catalog catalog = parseCatalog(products, warnings);
        MenuSettings menuSettings = MenuSettings.parse(menus, warnings);
        Configs configs = new Configs(settings, catalog, menuSettings, new Messages(messages));

        synchronized (lock) {
            productsYaml = products;
        }
        return new Loaded(configs, warnings);
    }

    private YamlConfiguration read(String name, boolean withDefaults) throws ConfigException {
        File file = new File(plugin.getDataFolder(), name);
        if (!file.exists()) {
            plugin.saveResource(name, false);
        }
        YamlConfiguration yaml = new YamlConfiguration();
        try {
            yaml.load(file);
        } catch (IOException | InvalidConfigurationException e) {
            throw new ConfigException("Could not read " + name + ": " + e.getMessage(), e);
        }
        if (withDefaults) {
            try (InputStream in = plugin.getResource(name)) {
                if (in != null) {
                    yaml.setDefaults(YamlConfiguration.loadConfiguration(new InputStreamReader(in, StandardCharsets.UTF_8)));
                    yaml.options().copyDefaults(true);
                }
            } catch (IOException e) {
                throw new ConfigException("Could not read bundled defaults of " + name + ": " + e.getMessage(), e);
            }
        }
        return yaml;
    }

    // ------------------------------------------------------------------ settings

    private Settings parseSettings(FileConfiguration cfg, List<String> warnings) {
        String currency = cfg.getString("store.currency-format", "₹{amount}");
        if (!currency.contains("{amount}")) {
            warnings.add("config.yml: store.currency-format must contain {amount}; appending it.");
            currency = currency + "{amount}";
        }

        String dbType = cfg.getString("database.type", "sqlite").toLowerCase(Locale.ROOT);
        if (!dbType.equals("sqlite")) {
            warnings.add("config.yml: database.type '" + dbType + "' is not implemented yet; using sqlite.");
            dbType = "sqlite";
        }

        String dbFile = cfg.getString("database.sqlite.file", "jstore.db");
        if (dbFile == null || dbFile.isBlank() || dbFile.contains("/") || dbFile.contains("\\") || dbFile.contains("..")) {
            warnings.add("config.yml: database.sqlite.file must be a plain file name; using jstore.db.");
            dbFile = "jstore.db";
        }

        boolean manual = cfg.getBoolean("payment.manual.enabled", true);
        String upi = cfg.getString("payment.manual.upi-id", "");
        if (manual && (upi == null || upi.isBlank())) {
            warnings.add("config.yml: payment.manual.upi-id is empty; players will not see where to pay.");
        }
        String qr = cfg.getString("payment.manual.qr-image", "");

        int maxPending = cfg.getInt("orders.max-pending-per-player", 5);
        if (maxPending < 1 || maxPending > 1000) {
            warnings.add("config.yml: orders.max-pending-per-player must be 1-1000; using 5.");
            maxPending = 5;
        }

        return new Settings(
                currency, dbType, dbFile, manual, upi == null ? "" : upi, qr == null ? "" : qr.trim(),
                cfg.getBoolean("payment.manual.reject-duplicate-references", true),
                maxPending,
                cfg.getBoolean("admin.require-shift-click", true),
                cfg.getBoolean("admin.notify-on-new-order", true),
                cfg.getBoolean("admin.notify-pending-on-join", true));
    }

    // ------------------------------------------------------------------ catalog

    static Catalog parseCatalog(FileConfiguration yaml, List<String> warnings) {
        List<Category> categories = new ArrayList<>();
        ConfigurationSection root = yaml.getConfigurationSection("categories");
        if (root == null) {
            warnings.add("products.yml: no 'categories' section found; the store will be empty.");
            return new Catalog(categories);
        }
        Set<String> seenCategories = new HashSet<>();
        for (String catId : root.getKeys(false)) {
            String path = "products.yml categories." + catId;
            ConfigurationSection cs = root.getConfigurationSection(catId);
            if (cs == null) {
                warnings.add(path + " is not a section; skipped.");
                continue;
            }
            if (!ID.matcher(catId).matches()) {
                warnings.add(path + ": ids may only contain letters, digits, '_' and '-' (max 32); category skipped.");
                continue;
            }
            if (!seenCategories.add(catId.toLowerCase(Locale.ROOT))) {
                warnings.add(path + ": duplicate category id (ids are case-insensitive); skipped.");
                continue;
            }

            List<Product> products = new ArrayList<>();
            ConfigurationSection ps = cs.getConfigurationSection("products");
            Set<String> seenProducts = new HashSet<>();
            if (ps != null) {
                for (String prodId : ps.getKeys(false)) {
                    String ppath = path + ".products." + prodId;
                    ConfigurationSection pc = ps.getConfigurationSection(prodId);
                    if (pc == null) {
                        warnings.add(ppath + " is not a section; skipped.");
                        continue;
                    }
                    if (!ID.matcher(prodId).matches()) {
                        warnings.add(ppath + ": ids may only contain letters, digits, '_' and '-' (max 32); product skipped.");
                        continue;
                    }
                    if (!seenProducts.add(prodId.toLowerCase(Locale.ROOT))) {
                        warnings.add(ppath + ": duplicate product id in this category; skipped.");
                        continue;
                    }
                    boolean enabled = pc.getBoolean("enabled", true);
                    double price = pc.getDouble("price", -1);
                    if (Double.isNaN(price) || Double.isInfinite(price)) {
                        price = -1;
                    }
                    if (enabled && price <= 0) {
                        warnings.add(ppath + ": 'price' must be greater than 0; product disabled.");
                        enabled = false;
                    }
                    List<String> commands = pc.getStringList("delivery-commands").stream()
                            .map(String::trim).filter(s -> !s.isEmpty()).toList();
                    if (enabled && commands.isEmpty()) {
                        warnings.add(ppath + ": no 'delivery-commands'; approving an order for it will FAIL.");
                    }
                    products.add(new Product(
                            prodId,
                            catId,
                            pc.getString("name", prodId),
                            Math.max(price, 0),
                            Materials.parse(pc.getString("material"), Material.PAPER, ppath, warnings),
                            pc.getInt("slot", -1),
                            Math.max(1, pc.getInt("page", 1)),
                            List.copyOf(pc.getStringList("description")),
                            commands,
                            enabled));
                }
            }
            categories.add(new Category(
                    catId,
                    cs.getString("name", catId),
                    Materials.parse(cs.getString("material"), Material.CHEST, path, warnings),
                    cs.getInt("slot", -1),
                    Math.max(1, cs.getInt("page", 1)),
                    List.copyOf(cs.getStringList("description")),
                    List.copyOf(products)));
        }
        return new Catalog(categories);
    }

    // ------------------------------------------------------------------ product editing (main thread)

    public AddResult addProduct(String category, String product, double price) {
        if (!ID.matcher(category).matches() || !ID.matcher(product).matches()) {
            return AddResult.INVALID_ID;
        }
        synchronized (lock) {
            boolean newCategory = false;
            String catKey = findKey(productsYaml.getConfigurationSection("categories"), category);
            if (catKey == null) {
                catKey = category;
                newCategory = true;
                ConfigurationSection created = productsYaml.createSection("categories." + catKey);
                created.set("name", "&f" + catKey);
                created.set("material", "CHEST");
                created.set("description", new ArrayList<>(List.of("&7Edit products.yml to describe this category.")));
            }
            String productsPath = "categories." + catKey + ".products";
            ConfigurationSection prods = productsYaml.getConfigurationSection(productsPath);
            if (prods == null) {
                prods = productsYaml.createSection(productsPath);
            }
            if (findKey(prods, product) != null) {
                return AddResult.EXISTS;
            }
            ConfigurationSection ps = prods.createSection(product);
            ps.set("name", "&f" + product);
            ps.set("price", price);
            ps.set("material", "PAPER");
            ps.set("enabled", false);
            ps.set("description", new ArrayList<>(List.of("&7Edit products.yml to describe this product.")));
            ps.set("delivery-commands", new ArrayList<String>());
            applyChange();
            return newCategory ? AddResult.CATEGORY_CREATED : AddResult.CREATED;
        }
    }

    public EditResult setPrice(String category, String product, double price) {
        if (Double.isNaN(price) || Double.isInfinite(price) || price <= 0) {
            return EditResult.INVALID;
        }
        synchronized (lock) {
            ConfigurationSection ps = productSection(category, product);
            if (ps == null) {
                return EditResult.NOT_FOUND;
            }
            ps.set("price", price);
            applyChange();
            return EditResult.OK;
        }
    }

    public EditResult setEnabled(String category, String product, boolean enabled) {
        synchronized (lock) {
            ConfigurationSection ps = productSection(category, product);
            if (ps == null) {
                return EditResult.NOT_FOUND;
            }
            if (enabled) {
                boolean hasCommands = ps.getStringList("delivery-commands").stream().anyMatch(s -> !s.isBlank());
                if (ps.getDouble("price", 0) <= 0 || !hasCommands) {
                    return EditResult.CANNOT_ENABLE;
                }
            }
            ps.set("enabled", enabled);
            applyChange();
            return EditResult.OK;
        }
    }

    private ConfigurationSection productSection(String category, String product) {
        ConfigurationSection cats = productsYaml.getConfigurationSection("categories");
        String catKey = findKey(cats, category);
        if (catKey == null) {
            return null;
        }
        ConfigurationSection prods = cats.getConfigurationSection(catKey + ".products");
        String prodKey = findKey(prods, product);
        return prodKey == null ? null : prods.getConfigurationSection(prodKey);
    }

    private static String findKey(ConfigurationSection section, String id) {
        if (section == null) {
            return null;
        }
        for (String key : section.getKeys(false)) {
            if (key.equalsIgnoreCase(id)) {
                return key;
            }
        }
        return null;
    }

    /** Rebuilds the catalog from the edited yaml, swaps it in and saves products.yml in the background. */
    private void applyChange() {
        Catalog catalog = parseCatalog(productsYaml, new ArrayList<>());
        Configs old = plugin.configs();
        plugin.setConfigs(new Configs(old.settings(), catalog, old.menus(), old.messages()));
        String data = productsYaml.saveToString();
        plugin.io(() -> writeProducts(data));
    }

    private void writeProducts(String data) {
        Path target = new File(plugin.getDataFolder(), "products.yml").toPath();
        Path tmp = target.resolveSibling("products.yml.tmp");
        try {
            Files.writeString(tmp, data, StandardCharsets.UTF_8);
            try {
                Files.move(tmp, target, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
            } catch (AtomicMoveNotSupportedException e) {
                Files.move(tmp, target, StandardCopyOption.REPLACE_EXISTING);
            }
        } catch (IOException e) {
            plugin.getLogger().log(Level.SEVERE, "Could not save products.yml", e);
        }
    }
}

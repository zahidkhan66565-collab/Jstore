package com.jstore.config;

import com.jstore.JStorePlugin;
import com.jstore.model.Catalog;
import com.jstore.model.Category;
import com.jstore.model.Product;
import com.jstore.util.Durations;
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
import java.util.Arrays;
import java.util.Comparator;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.logging.Level;
import java.util.regex.Pattern;

/**
 * Loads and validates config.yml, secrets.yml, messages.yml, menus.yml and the category files in
 * plugins/JStore/category/, and edits the category files for the in-game product commands.
 */
public final class ConfigManager {

    public record Loaded(Configs configs, List<String> warnings) {
    }

    public enum AddResult { CREATED, CATEGORY_CREATED, EXISTS, INVALID_ID }

    public enum EditResult { OK, NOT_FOUND, CANNOT_ENABLE, INVALID }

    private static final class CategoryFile {
        final String id;
        final File file;
        final YamlConfiguration yaml;

        CategoryFile(String id, File file, YamlConfiguration yaml) {
            this.id = id;
            this.file = file;
            this.yaml = yaml;
        }
    }

    private static final Pattern ID = Pattern.compile("[A-Za-z0-9_\\-]{1,32}");
    private static final String EMPTY_SECRETS = "# JStore secrets - keep this file private and never share it.\n"
            + "# Telegram: create a bot with @BotFather, paste its token here.\n"
            + "telegram-bot-token: \"\"\n"
            + "# Discord: channel settings > Integrations > Webhooks > copy the URL.\n"
            + "discord-webhook-url: \"\"\n";

    private final JStorePlugin plugin;
    private final Object lock = new Object();
    private final Map<String, CategoryFile> categoryFiles = new LinkedHashMap<>();

    public ConfigManager(JStorePlugin plugin) {
        this.plugin = plugin;
    }

    /** Reads every file into a new snapshot. Nothing is applied here, so a failure leaves the old config intact. */
    public Loaded load() throws ConfigException {
        List<String> warnings = new ArrayList<>();
        YamlConfiguration config = read("config.yml", true);
        YamlConfiguration messages = read("messages.yml", true);
        YamlConfiguration menus = read("menus.yml", true);
        YamlConfiguration secrets = readSecrets();

        Map<String, CategoryFile> loadedFiles = readCategoryFiles(warnings);
        Settings settings = Settings.parse(config, secrets, warnings);
        Catalog catalog = parseCatalog(loadedFiles, warnings);
        MenuSettings menuSettings = MenuSettings.parse(menus, warnings);
        Configs configs = new Configs(settings, catalog, menuSettings, new Messages(messages));

        synchronized (lock) {
            categoryFiles.clear();
            categoryFiles.putAll(loadedFiles);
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

    private YamlConfiguration readSecrets() throws ConfigException {
        File file = new File(plugin.getDataFolder(), "secrets.yml");
        if (!file.exists()) {
            try {
                plugin.getDataFolder().mkdirs();
                Files.writeString(file.toPath(), EMPTY_SECRETS, StandardCharsets.UTF_8);
            } catch (IOException e) {
                throw new ConfigException("Could not create secrets.yml: " + e.getMessage(), e);
            }
        }
        YamlConfiguration yaml = new YamlConfiguration();
        try {
            yaml.load(file);
        } catch (IOException | InvalidConfigurationException e) {
            throw new ConfigException("Could not read secrets.yml: " + e.getMessage(), e);
        }
        return yaml;
    }

    // ------------------------------------------------------------------ category files

    private Map<String, CategoryFile> readCategoryFiles(List<String> warnings) throws ConfigException {
        File folder = new File(plugin.getDataFolder(), "category");
        if (!folder.exists()) {
            if (!folder.mkdirs()) {
                throw new ConfigException("Could not create the folder plugins/JStore/category", null);
            }
            File legacy = new File(plugin.getDataFolder(), "products.yml");
            if (legacy.isFile()) {
                migrateLegacyProducts(legacy, folder, warnings);
            } else {
                plugin.saveResource("category/ranks.yml", false);
                plugin.saveResource("category/currency.yml", false);
            }
        }
        File[] files = folder.listFiles((dir, name) -> name.toLowerCase(Locale.ROOT).endsWith(".yml"));
        Map<String, CategoryFile> result = new LinkedHashMap<>();
        if (files == null) {
            return result;
        }
        Arrays.sort(files, Comparator.comparing(File::getName));
        for (File file : files) {
            String name = file.getName();
            String id = name.substring(0, name.length() - 4);
            if (!ID.matcher(id).matches()) {
                warnings.add("category/" + name + ": the file name (the category id) may only contain letters, digits, "
                        + "'_' and '-' (max 32); file skipped.");
                continue;
            }
            if (result.containsKey(id.toLowerCase(Locale.ROOT))) {
                warnings.add("category/" + name + ": duplicate category id (ids are case-insensitive); skipped.");
                continue;
            }
            YamlConfiguration yaml = new YamlConfiguration();
            try {
                yaml.load(file);
            } catch (IOException | InvalidConfigurationException e) {
                warnings.add("category/" + name + " could not be read and was skipped: " + firstLine(e.getMessage()));
                continue;
            }
            result.put(id.toLowerCase(Locale.ROOT), new CategoryFile(id, file, yaml));
        }
        return result;
    }

    private static String firstLine(String message) {
        if (message == null) {
            return "unknown error";
        }
        int newline = message.indexOf('\n');
        return newline < 0 ? message : message.substring(0, newline);
    }

    /** Version 0.2.0 used one products.yml. Every category becomes category/<id>.yml; the old file is kept. */
    private void migrateLegacyProducts(File legacy, File folder, List<String> warnings) throws ConfigException {
        YamlConfiguration old = new YamlConfiguration();
        try {
            old.load(legacy);
        } catch (IOException | InvalidConfigurationException e) {
            throw new ConfigException("Could not read products.yml for the upgrade: " + e.getMessage(), e);
        }
        ConfigurationSection root = old.getConfigurationSection("categories");
        int count = 0;
        if (root != null) {
            for (String id : root.getKeys(false)) {
                ConfigurationSection cs = root.getConfigurationSection(id);
                if (cs == null || !ID.matcher(id).matches()) {
                    warnings.add("products.yml: category '" + id + "' could not be converted and was skipped.");
                    continue;
                }
                YamlConfiguration out = new YamlConfiguration();
                for (String key : cs.getKeys(true)) {
                    Object value = cs.get(key);
                    if (!(value instanceof ConfigurationSection)) {
                        out.set(key, value);
                    }
                }
                try {
                    out.save(new File(folder, id + ".yml"));
                    count++;
                } catch (IOException e) {
                    throw new ConfigException("Could not write category/" + id + ".yml: " + e.getMessage(), e);
                }
            }
        }
        try {
            Files.move(legacy.toPath(), legacy.toPath().resolveSibling("products.yml.migrated-0.2.0"),
                    StandardCopyOption.REPLACE_EXISTING);
        } catch (IOException e) {
            warnings.add("products.yml was converted but could not be renamed: " + e.getMessage());
        }
        plugin.getLogger().info("Upgraded products.yml: " + count + " categor" + (count == 1 ? "y" : "ies")
                + " converted to plugins/JStore/category/. The old file was kept as products.yml.migrated-0.2.0.");
    }

    // ------------------------------------------------------------------ parsing

    private static Catalog parseCatalog(Map<String, CategoryFile> files, List<String> warnings) {
        List<Category> categories = new ArrayList<>();
        for (CategoryFile file : files.values()) {
            Category category = parseCategory(file.id, file.yaml, "category/" + file.file.getName(), warnings);
            if (category != null) {
                categories.add(category);
            }
        }
        return new Catalog(categories);
    }

    static Category parseCategory(String catId, FileConfiguration yaml, String where, List<String> warnings) {
        List<Product> products = new ArrayList<>();
        ConfigurationSection ps = yaml.getConfigurationSection("products");
        Set<String> seen = new HashSet<>();
        if (ps == null) {
            warnings.add(where + ": no 'products' section; the category is empty.");
        } else {
            for (String prodId : ps.getKeys(false)) {
                Product product = parseProduct(catId, prodId, ps.getConfigurationSection(prodId), where, seen, warnings);
                if (product != null) {
                    products.add(product);
                }
            }
        }
        return new Category(
                catId,
                yaml.getString("name", catId),
                Materials.parse(yaml.getString("material"), Material.CHEST, where, warnings),
                yaml.getInt("slot", -1),
                Math.max(1, yaml.getInt("page", 1)),
                List.copyOf(yaml.getStringList("description")),
                List.copyOf(products));
    }

    private static Product parseProduct(String catId, String prodId, ConfigurationSection pc, String where,
                                        Set<String> seen, List<String> warnings) {
        String path = where + " products." + prodId;
        if (pc == null) {
            warnings.add(path + " is not a section; skipped.");
            return null;
        }
        if (!ID.matcher(prodId).matches()) {
            warnings.add(path + ": ids may only contain letters, digits, '_' and '-' (max 32); product skipped.");
            return null;
        }
        if (!seen.add(prodId.toLowerCase(Locale.ROOT))) {
            warnings.add(path + ": duplicate product id in this category; skipped.");
            return null;
        }
        boolean enabled = pc.getBoolean("enabled", true);
        double price = pc.getDouble("price", -1);
        if (Double.isNaN(price) || Double.isInfinite(price)) {
            price = -1;
        }
        if (enabled && price <= 0) {
            warnings.add(path + ": 'price' must be greater than 0; product disabled.");
            enabled = false;
        }
        double sale = pc.getDouble("sale-price", 0);
        if (Double.isNaN(sale) || Double.isInfinite(sale) || sale < 0 || (sale > 0 && sale >= price)) {
            if (sale != 0) {
                warnings.add(path + ": 'sale-price' must be above 0 and below 'price'; ignored.");
            }
            sale = 0;
        }
        List<String> commands = clean(pc.getStringList("delivery-commands"));
        if (enabled && commands.isEmpty()) {
            warnings.add(path + ": no 'delivery-commands'; approving an order for it will FAIL.");
        }
        long duration = Durations.parseSeconds(pc.getString("duration", "0"));
        if (duration < 0) {
            warnings.add(path + ": 'duration' is invalid (examples: 30d, 12h, 1d12h); the product is permanent.");
            duration = 0;
        }
        List<String> expire = clean(pc.getStringList("expire-commands"));
        if (enabled && duration > 0 && expire.isEmpty()) {
            warnings.add(path + ": has a 'duration' but no 'expire-commands'; nothing will be removed when it ends.");
        }
        long cooldown = Durations.parseSeconds(pc.getString("cooldown", "0"));
        if (cooldown < 0) {
            warnings.add(path + ": 'cooldown' is invalid (examples: 1d, 12h); ignored.");
            cooldown = 0;
        }
        int limit = Math.max(0, pc.getInt("limit-per-player", 0));
        int stock = pc.getInt("stock", -1);
        if (stock < -1) {
            stock = -1;
        }
        return new Product(
                prodId,
                catId,
                pc.getString("name", prodId),
                Math.max(price, 0),
                sale,
                Materials.parse(pc.getString("material"), Material.PAPER, path, warnings),
                pc.getInt("slot", -1),
                Math.max(1, pc.getInt("page", 1)),
                List.copyOf(pc.getStringList("description")),
                commands,
                clean(pc.getStringList("refund-commands")),
                expire,
                duration,
                pc.getBoolean("require-online", false),
                limit,
                stock,
                cooldown,
                pc.getBoolean("giftable", true),
                enabled);
    }

    private static List<String> clean(List<String> lines) {
        return lines.stream().map(String::trim).filter(s -> !s.isEmpty()).toList();
    }

    // ------------------------------------------------------------------ product editing (main thread)

    public AddResult addProduct(String category, String product, double price) {
        if (!ID.matcher(category).matches() || !ID.matcher(product).matches()) {
            return AddResult.INVALID_ID;
        }
        synchronized (lock) {
            boolean newCategory = false;
            CategoryFile file = categoryFiles.get(category.toLowerCase(Locale.ROOT));
            if (file == null) {
                newCategory = true;
                YamlConfiguration yaml = new YamlConfiguration();
                yaml.set("name", "&f" + category);
                yaml.set("material", "CHEST");
                yaml.set("description", new ArrayList<>(List.of("&7Edit this category file to describe it.")));
                file = new CategoryFile(category, new File(plugin.getDataFolder(), "category/" + category + ".yml"), yaml);
                categoryFiles.put(category.toLowerCase(Locale.ROOT), file);
            }
            ConfigurationSection prods = file.yaml.getConfigurationSection("products");
            if (prods == null) {
                prods = file.yaml.createSection("products");
            }
            if (findKey(prods, product) != null) {
                return AddResult.EXISTS;
            }
            ConfigurationSection ps = prods.createSection(product);
            ps.set("name", "&f" + product);
            ps.set("price", price);
            ps.set("material", "PAPER");
            ps.set("enabled", false);
            ps.set("description", new ArrayList<>(List.of("&7Edit the category file to describe this product.")));
            ps.set("delivery-commands", new ArrayList<String>());
            applyChange(file);
            return newCategory ? AddResult.CATEGORY_CREATED : AddResult.CREATED;
        }
    }

    public EditResult setPrice(String category, String product, double price) {
        if (Double.isNaN(price) || Double.isInfinite(price) || price <= 0) {
            return EditResult.INVALID;
        }
        synchronized (lock) {
            CategoryFile file = categoryFiles.get(category.toLowerCase(Locale.ROOT));
            ConfigurationSection ps = productSection(file, product);
            if (ps == null) {
                return EditResult.NOT_FOUND;
            }
            ps.set("price", price);
            double sale = ps.getDouble("sale-price", 0);
            if (sale >= price) {
                ps.set("sale-price", null);
            }
            applyChange(file);
            return EditResult.OK;
        }
    }

    /** @param salePrice 0 or less removes the sale */
    public EditResult setSalePrice(String category, String product, double salePrice) {
        synchronized (lock) {
            CategoryFile file = categoryFiles.get(category.toLowerCase(Locale.ROOT));
            ConfigurationSection ps = productSection(file, product);
            if (ps == null) {
                return EditResult.NOT_FOUND;
            }
            if (salePrice > 0 && (Double.isNaN(salePrice) || Double.isInfinite(salePrice)
                    || salePrice >= ps.getDouble("price", 0))) {
                return EditResult.INVALID;
            }
            ps.set("sale-price", salePrice > 0 ? salePrice : null);
            applyChange(file);
            return EditResult.OK;
        }
    }

    public EditResult setEnabled(String category, String product, boolean enabled) {
        synchronized (lock) {
            CategoryFile file = categoryFiles.get(category.toLowerCase(Locale.ROOT));
            ConfigurationSection ps = productSection(file, product);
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
            applyChange(file);
            return EditResult.OK;
        }
    }

    private static ConfigurationSection productSection(CategoryFile file, String product) {
        if (file == null) {
            return null;
        }
        ConfigurationSection prods = file.yaml.getConfigurationSection("products");
        String key = findKey(prods, product);
        return key == null ? null : prods.getConfigurationSection(key);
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

    /** Rebuilds the catalog from the edited files, swaps it in and saves the changed file in the background. */
    private void applyChange(CategoryFile changed) {
        Catalog catalog = parseCatalog(categoryFiles, new ArrayList<>());
        Configs old = plugin.configs();
        plugin.setConfigs(new Configs(old.settings(), catalog, old.menus(), old.messages()));
        String data = changed.yaml.saveToString();
        File target = changed.file;
        plugin.io(() -> writeFile(target, data));
    }

    private void writeFile(File file, String data) {
        Path target = file.toPath();
        Path tmp = target.resolveSibling(file.getName() + ".tmp");
        try {
            Files.createDirectories(target.getParent());
            Files.writeString(tmp, data, StandardCharsets.UTF_8);
            try {
                Files.move(tmp, target, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
            } catch (AtomicMoveNotSupportedException e) {
                Files.move(tmp, target, StandardCopyOption.REPLACE_EXISTING);
            }
        } catch (IOException e) {
            plugin.getLogger().log(Level.SEVERE, "Could not save " + file.getName(), e);
        }
    }
}

package com.jstore.config;

import com.jstore.util.Money;
import com.jstore.util.UpiUri;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.FileConfiguration;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Pattern;
import java.util.regex.PatternSyntaxException;

/** Immutable snapshot of config.yml (+ the secrets from secrets.yml). Validated while it is read. */
public final class Settings {

    public enum QrMode { OFF, STATIC, DYNAMIC }

    public record Events(boolean newOrder, boolean deliveryFailed, boolean approved) {
    }

    public record LoyaltyTier(String name, double spent, List<String> commands) {
    }

    private static final Pattern DEFAULT_REFERENCE = Pattern.compile("^[A-Za-z0-9][A-Za-z0-9_/-]{3,31}$");

    private final String currencyFormat;
    private final boolean startupBanner;
    private final String databaseType;
    private final String databaseFile;
    private final boolean backupEnabled;
    private final int backupKeep;
    private final int maxPendingPerPlayer;
    private final int orderExpireMinutes;
    private final boolean giftsEnabled;
    private final boolean couponsEnabled;
    private final boolean walletEnabled;
    private final double minTopup;
    private final double maxTopup;
    private final boolean manualEnabled;
    private final String upiId;
    private final String payeeName;
    private final Pattern referencePattern;
    private final boolean rejectDuplicateReferences;
    private final QrMode qrMode;
    private final String qrFolder;
    private final boolean qrAutoGive;
    private final int qrDurationSeconds;
    private final int qrWarnSeconds;
    private final int qrPoolSize;
    private final String currencyCode;
    private final boolean adminRequireShift;
    private final boolean notifyNewOrder;
    private final boolean notifyPendingOnJoin;
    private final int reminderDays;
    private final boolean loyaltyEnabled;
    private final List<LoyaltyTier> loyaltyTiers;
    private final boolean discordEnabled;
    private final String discordWebhook;
    private final Events discordEvents;
    private final boolean telegramEnabled;
    private final String telegramToken;
    private final Set<Long> telegramAdminIds;
    private final Events telegramEvents;

    private Settings(FileConfiguration cfg, FileConfiguration secrets, List<String> warnings) {
        String currency = cfg.getString("store.currency-format", "\u20b9{amount}");
        if (!currency.contains("{amount}")) {
            warnings.add("config.yml: store.currency-format must contain {amount}; appending it.");
            currency = currency + "{amount}";
        }
        currencyFormat = currency;
        startupBanner = cfg.getBoolean("store.startup-banner", true);

        String dbType = cfg.getString("database.type", "sqlite").toLowerCase(Locale.ROOT);
        if (!dbType.equals("sqlite")) {
            warnings.add("config.yml: database.type '" + dbType + "' is not implemented yet; using sqlite.");
            dbType = "sqlite";
        }
        databaseType = dbType;
        String dbFile = cfg.getString("database.sqlite.file", "jstore.db");
        if (dbFile == null || dbFile.isBlank() || dbFile.contains("/") || dbFile.contains("\\") || dbFile.contains("..")) {
            warnings.add("config.yml: database.sqlite.file must be a plain file name; using jstore.db.");
            dbFile = "jstore.db";
        }
        databaseFile = dbFile;
        backupEnabled = cfg.getBoolean("database.backup.enabled", true);
        backupKeep = clamp(cfg.getInt("database.backup.keep", 7), 1, 365, 7, "database.backup.keep", warnings);

        maxPendingPerPlayer = clamp(cfg.getInt("orders.max-pending-per-player", 5), 1, 1000, 5,
                "orders.max-pending-per-player", warnings);
        orderExpireMinutes = clamp(cfg.getInt("orders.expire-after-minutes", 120), 0, 525600, 120,
                "orders.expire-after-minutes", warnings);

        giftsEnabled = cfg.getBoolean("gifts.enabled", true);
        couponsEnabled = cfg.getBoolean("coupons.enabled", true);
        walletEnabled = cfg.getBoolean("wallet.enabled", true);
        double min = cfg.getDouble("wallet.min-topup", 10);
        double max = cfg.getDouble("wallet.max-topup", 10000);
        if (!(min > 0) || !(max >= min) || Double.isInfinite(max)) {
            warnings.add("config.yml: wallet.min-topup/max-topup are invalid; using 10 and 10000.");
            min = 10;
            max = 10000;
        }
        minTopup = min;
        maxTopup = max;

        manualEnabled = cfg.getBoolean("payment.manual.enabled", true);
        String upi = cfg.getString("payment.manual.upi-id", "");
        upiId = upi == null ? "" : upi.trim();
        if (manualEnabled && upiId.isEmpty()) {
            warnings.add("config.yml: payment.manual.upi-id is empty; players will not see where to pay.");
        } else if (manualEnabled && !UpiUri.isValidId(upiId)) {
            warnings.add("config.yml: payment.manual.upi-id '" + upiId + "' does not look like a UPI ID (name@bank); "
                    + "the generated QR code is disabled.");
        }
        String payee = cfg.getString("payment.manual.payee-name", "Store");
        payeeName = payee == null || payee.isBlank() ? "Store" : payee.trim();
        Pattern pattern = DEFAULT_REFERENCE;
        try {
            pattern = Pattern.compile(cfg.getString("payment.manual.reference-pattern", DEFAULT_REFERENCE.pattern()));
        } catch (PatternSyntaxException e) {
            warnings.add("config.yml: payment.manual.reference-pattern is not a valid regular expression; "
                    + "using the default.");
        }
        referencePattern = pattern;
        rejectDuplicateReferences = cfg.getBoolean("payment.manual.reject-duplicate-references", true);

        String mode = cfg.getString("payment.qr.mode", "auto").toLowerCase(Locale.ROOT);
        QrMode resolved;
        switch (mode) {
            case "off" -> resolved = QrMode.OFF;
            case "static" -> resolved = QrMode.STATIC;
            case "dynamic" -> resolved = QrMode.DYNAMIC;
            case "auto" -> resolved = UpiUri.isValidId(upiId) ? QrMode.DYNAMIC : QrMode.STATIC;
            default -> {
                warnings.add("config.yml: payment.qr.mode must be auto, dynamic, static or off; using auto.");
                resolved = UpiUri.isValidId(upiId) ? QrMode.DYNAMIC : QrMode.STATIC;
            }
        }
        if (resolved == QrMode.DYNAMIC && !UpiUri.isValidId(upiId)) {
            warnings.add("config.yml: payment.qr.mode is dynamic but the UPI ID is missing/invalid; using static.");
            resolved = QrMode.STATIC;
        }
        qrMode = resolved;
        String folder = cfg.getString("payment.qr.folder", "qr");
        if (folder == null || folder.isBlank() || folder.contains("/") || folder.contains("\\") || folder.contains("..")) {
            warnings.add("config.yml: payment.qr.folder must be a plain folder name; using 'qr'.");
            folder = "qr";
        }
        qrFolder = folder;
        qrAutoGive = cfg.getBoolean("payment.qr.auto-give", true);
        qrDurationSeconds = clamp(cfg.getInt("payment.qr.duration-seconds", 600), 30, 86400, 600,
                "payment.qr.duration-seconds", warnings);
        qrWarnSeconds = clamp(cfg.getInt("payment.qr.warn-seconds", 60), 5, qrDurationSeconds, 60,
                "payment.qr.warn-seconds", warnings);
        qrPoolSize = clamp(cfg.getInt("payment.qr.pool-size", 20), 1, 200, 20, "payment.qr.pool-size", warnings);
        String code = cfg.getString("payment.qr.currency-code", "INR");
        currencyCode = code == null || code.isBlank() ? "INR" : code.trim().toUpperCase(Locale.ROOT);

        adminRequireShift = cfg.getBoolean("admin.require-shift-click", true);
        notifyNewOrder = cfg.getBoolean("admin.notify-on-new-order", true);
        notifyPendingOnJoin = cfg.getBoolean("admin.notify-pending-on-join", true);
        reminderDays = clamp(cfg.getInt("subscriptions.reminder-days", 3), 0, 365, 3, "subscriptions.reminder-days",
                warnings);

        loyaltyEnabled = cfg.getBoolean("loyalty.enabled", false);
        List<LoyaltyTier> tiers = new ArrayList<>();
        Set<String> tierNames = new HashSet<>();
        ConfigurationSection tierSection = cfg.getConfigurationSection("loyalty.tiers");
        if (tierSection != null) {
            for (String name : tierSection.getKeys(false)) {
                double spent = tierSection.getDouble(name + ".spent", -1);
                List<String> commands = tierSection.getStringList(name + ".commands").stream()
                        .map(String::trim).filter(s -> !s.isEmpty()).toList();
                if (!(spent > 0) || commands.isEmpty() || !tierNames.add(name.toLowerCase(Locale.ROOT))) {
                    warnings.add("config.yml: loyalty tier '" + name + "' needs a unique name, spent > 0 and commands; "
                            + "skipped.");
                    continue;
                }
                tiers.add(new LoyaltyTier(name, spent, commands));
            }
        }
        loyaltyTiers = List.copyOf(tiers);

        discordEnabled = cfg.getBoolean("notifications.discord.enabled", false);
        String hook = secrets.getString("discord-webhook-url", "");
        discordWebhook = hook == null ? "" : hook.trim();
        if (discordEnabled && !discordWebhook.startsWith("https://")) {
            warnings.add("notifications.discord is enabled but secrets.yml has no valid discord-webhook-url.");
        }
        discordEvents = events(cfg, "notifications.discord.events");

        telegramEnabled = cfg.getBoolean("notifications.telegram.enabled", false);
        String token = secrets.getString("telegram-bot-token", "");
        telegramToken = token == null ? "" : token.trim();
        Set<Long> ids = new HashSet<>();
        for (String raw : cfg.getStringList("notifications.telegram.admin-ids")) {
            try {
                ids.add(Long.parseLong(raw.trim()));
            } catch (NumberFormatException e) {
                warnings.add("config.yml: notifications.telegram.admin-ids contains '" + raw + "' which is not a number.");
            }
        }
        for (long id : cfg.getLongList("notifications.telegram.admin-ids")) {
            ids.add(id);
        }
        telegramAdminIds = Set.copyOf(ids);
        if (telegramEnabled && (telegramToken.isEmpty() || telegramAdminIds.isEmpty())) {
            warnings.add("notifications.telegram is enabled but secrets.yml has no telegram-bot-token or "
                    + "config.yml has no admin-ids; Telegram is disabled.");
        }
        telegramEvents = events(cfg, "notifications.telegram.events");
    }

    public static Settings parse(FileConfiguration cfg, FileConfiguration secrets, List<String> warnings) {
        return new Settings(cfg, secrets, warnings);
    }

    private static Events events(FileConfiguration cfg, String path) {
        return new Events(
                cfg.getBoolean(path + ".new-order", true),
                cfg.getBoolean(path + ".delivery-failed", true),
                cfg.getBoolean(path + ".approved", false));
    }

    private static int clamp(int value, int min, int max, int fallback, String path, List<String> warnings) {
        if (value < min || value > max) {
            warnings.add("config.yml: " + path + " must be between " + min + " and " + max + "; using " + fallback + ".");
            return Math.max(min, Math.min(max, fallback));
        }
        return value;
    }

    public String money(double value) {
        return currencyFormat.replace("{amount}", Money.plain(value));
    }

    public String currencyFormat() { return currencyFormat; }
    public boolean startupBanner() { return startupBanner; }
    public String databaseType() { return databaseType; }
    public String databaseFile() { return databaseFile; }
    public boolean backupEnabled() { return backupEnabled; }
    public int backupKeep() { return backupKeep; }
    public int maxPendingPerPlayer() { return maxPendingPerPlayer; }
    public int orderExpireMinutes() { return orderExpireMinutes; }
    public boolean giftsEnabled() { return giftsEnabled; }
    public boolean couponsEnabled() { return couponsEnabled; }
    public boolean walletEnabled() { return walletEnabled; }
    public double minTopup() { return minTopup; }
    public double maxTopup() { return maxTopup; }
    public boolean manualEnabled() { return manualEnabled; }
    public String upiId() { return upiId; }
    public String payeeName() { return payeeName; }
    public Pattern referencePattern() { return referencePattern; }
    public boolean rejectDuplicateReferences() { return rejectDuplicateReferences; }
    public QrMode qrMode() { return qrMode; }
    public String qrFolder() { return qrFolder; }
    public boolean qrAutoGive() { return qrAutoGive; }
    public int qrDurationSeconds() { return qrDurationSeconds; }
    public int qrWarnSeconds() { return qrWarnSeconds; }
    public int qrPoolSize() { return qrPoolSize; }
    public String currencyCode() { return currencyCode; }
    public boolean adminRequireShift() { return adminRequireShift; }
    public boolean notifyNewOrder() { return notifyNewOrder; }
    public boolean notifyPendingOnJoin() { return notifyPendingOnJoin; }
    public int reminderDays() { return reminderDays; }
    public boolean loyaltyEnabled() { return loyaltyEnabled; }
    public List<LoyaltyTier> loyaltyTiers() { return loyaltyTiers; }
    public boolean discordEnabled() { return discordEnabled && discordWebhook.startsWith("https://"); }
    public String discordWebhook() { return discordWebhook; }
    public Events discordEvents() { return discordEvents; }
    public boolean telegramEnabled() { return telegramEnabled && !telegramToken.isEmpty() && !telegramAdminIds.isEmpty(); }
    public String telegramToken() { return telegramToken; }
    public Set<Long> telegramAdminIds() { return telegramAdminIds; }
    public Events telegramEvents() { return telegramEvents; }
}

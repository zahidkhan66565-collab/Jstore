package com.jstore;

import com.jstore.command.JStoreCommand;
import com.jstore.command.StoreAdminCommand;
import com.jstore.command.StoreCommand;
import com.jstore.command.StoreCouponCommand;
import com.jstore.command.StoreGiftCommand;
import com.jstore.command.StoreHelpCommand;
import com.jstore.command.StoreOrdersCommand;
import com.jstore.command.StorePayCommand;
import com.jstore.command.WalletCommand;
import com.jstore.config.ConfigException;
import com.jstore.config.ConfigManager;
import com.jstore.config.Configs;
import com.jstore.config.Messages;
import com.jstore.config.Settings;
import com.jstore.database.CouponRepository;
import com.jstore.database.DatabaseProvider;
import com.jstore.database.OrderRepository;
import com.jstore.database.SqlRepository;
import com.jstore.database.SqliteProvider;
import com.jstore.database.WalletRepository;
import com.jstore.gui.GuiListener;
import com.jstore.gui.MenuManager;
import com.jstore.integration.Integrations;
import com.jstore.integration.JStoreExpansion;
import com.jstore.listener.JoinListener;
import com.jstore.model.Order;
import com.jstore.payment.ManualPaymentProvider;
import com.jstore.payment.PaymentRegistry;
import com.jstore.qr.QrListener;
import com.jstore.qr.QrService;
import com.jstore.service.BackupService;
import com.jstore.service.CouponService;
import com.jstore.service.DeliveryService;
import com.jstore.service.Notifier;
import com.jstore.service.OrderService;
import com.jstore.service.SweepService;
import com.jstore.service.WalletService;
import com.jstore.util.Ph;
import com.jstore.util.Text;
import org.bukkit.Bukkit;
import org.bukkit.command.CommandExecutor;
import org.bukkit.command.CommandSender;
import org.bukkit.command.PluginCommand;
import org.bukkit.command.TabCompleter;
import org.bukkit.entity.Player;
import org.bukkit.plugin.java.JavaPlugin;

import java.io.File;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.logging.Level;

public final class JStorePlugin extends JavaPlugin {

    private volatile Configs configs;
    private volatile int pendingCount;
    private ConfigManager configManager;
    private ExecutorService dbExecutor;
    private ExecutorService ioExecutor;
    private DatabaseProvider database;
    private SqlRepository repository;
    private PaymentRegistry payments;
    private QrService qr;
    private DeliveryService delivery;
    private OrderService orderService;
    private CouponService couponService;
    private WalletService walletService;
    private Notifier notifier;
    private Integrations integrations;
    private SweepService sweep;
    private BackupService backups;
    private MenuManager menus;

    @Override
    public void onEnable() {
        configManager = new ConfigManager(this);
        List<String> warnings = new ArrayList<>();
        try {
            ConfigManager.Loaded loaded = configManager.load();
            configs = loaded.configs();
            warnings.addAll(loaded.warnings());
        } catch (ConfigException e) {
            getLogger().log(Level.SEVERE, "Could not load the configuration: " + e.getMessage(), e.getCause());
            getServer().getPluginManager().disablePlugin(this);
            return;
        }

        dbExecutor = Executors.newSingleThreadExecutor(runnable -> daemon(runnable, "JStore-DB"));
        ioExecutor = Executors.newSingleThreadExecutor(runnable -> daemon(runnable, "JStore-IO"));

        Settings settings = configs.settings();
        database = new SqliteProvider(new File(getDataFolder(), settings.databaseFile()), getLogger());
        repository = new SqlRepository(database, dbExecutor, getLogger());
        List<String> notes = new ArrayList<>();
        int couponCount;
        try {
            repository.initialize().get(60, TimeUnit.SECONDS);
            List<Order> recovered = repository.recoverInterruptedDeliveries().get(30, TimeUnit.SECONDS);
            for (Order order : recovered) {
                String text = "order #" + order.id() + " (" + order.recipientName() + ", " + order.categoryId() + "/"
                        + order.productId() + ") was interrupted by a server stop after " + order.commandsDone()
                        + " command(s). It is now FAILED: check the player and use /storeadmin retry " + order.id();
                getLogger().warning("[Delivery] " + text);
                warnings.add(text);
            }
            int subs = repository.recoverSubscriptions().get(30, TimeUnit.SECONDS);
            if (subs > 0) {
                String text = subs + " subscription(s) were being ended when the server stopped. They are marked "
                        + "FAILED: check /storeadmin subs and remove the rank/perk manually if needed.";
                getLogger().warning("[Subscription] " + text);
                warnings.add(text);
            }
            couponCount = repository.countCoupons().get(30, TimeUnit.SECONDS);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            fatal("Interrupted while opening the database", e);
            return;
        } catch (ExecutionException | TimeoutException e) {
            fatal("Could not open the database", e);
            return;
        }

        payments = new PaymentRegistry();
        payments.register(new ManualPaymentProvider(this));
        qr = new QrService(this);
        qr.reload();
        menus = new MenuManager();
        notifier = new Notifier(this);
        walletService = new WalletService(this);
        couponService = new CouponService(this);
        delivery = new DeliveryService(this);
        orderService = new OrderService(this);
        sweep = new SweepService(this);
        backups = new BackupService(this, database);
        integrations = new Integrations(this);

        getServer().getPluginManager().registerEvents(new GuiListener(this), this);
        getServer().getPluginManager().registerEvents(new JoinListener(this), this);
        getServer().getPluginManager().registerEvents(new QrListener(this), this);

        register("store", new StoreCommand(this));
        register("storeorders", new StoreOrdersCommand(this));
        register("storehelp", new StoreHelpCommand(this));
        register("storepay", new StorePayCommand(this));
        register("storegift", new StoreGiftCommand(this));
        register("storecoupon", new StoreCouponCommand(this));
        register("wallet", new WalletCommand(this));
        register("jstore", new JStoreCommand(this));
        register("storeadmin", new StoreAdminCommand(this));

        integrations.start();
        if (integrations.telegramActive()) {
            notes.add("Telegram approvals: active");
        }
        if (settings.discordEnabled()) {
            notes.add("Discord notifications: active");
        }
        if (getServer().getPluginManager().getPlugin("PlaceholderAPI") != null) {
            try {
                new JStoreExpansion(this).register();
                notes.add("PlaceholderAPI: placeholders registered");
            } catch (RuntimeException | LinkageError e) {
                getLogger().log(Level.WARNING, "Could not register the PlaceholderAPI expansion", e);
            }
        }
        notes.add("Database: " + database.name() + " | Payments: " + (settings.manualEnabled() ? "manual (UPI)" : "off")
                + " | QR: " + settings.qrMode().name().toLowerCase());

        // Background jobs: QR timer every second, sweep every minute, static QR folder every minute, backup daily.
        Bukkit.getScheduler().runTaskTimer(this, qr::tick, 20L, 20L);
        Bukkit.getScheduler().runTaskTimer(this, sweep::sweep, 100L, 1200L);
        Bukkit.getScheduler().runTaskTimer(this, () -> io(qr::rescan), 1200L, 1200L);
        Bukkit.getScheduler().runTaskTimer(this, backups::backupIfDue, 200L, 1728000L);

        if (settings.startupBanner()) {
            StartupBanner.print(getDescription().getVersion(), configs, couponCount, warnings, notes);
        } else {
            warnings.forEach(warning -> getLogger().warning(warning));
            getLogger().info("JStore " + getDescription().getVersion() + " enabled.");
        }
    }

    @Override
    public void onDisable() {
        if (qr != null) {
            qr.shutdown();
        }
        if (menus != null) {
            menus.closeAll();
        }
        if (integrations != null) {
            integrations.stop();
        }
        shutdown(ioExecutor, 10);
        shutdown(dbExecutor, 15);
        if (database != null) {
            database.close();
        }
    }

    private void fatal(String message, Throwable error) {
        getLogger().log(Level.SEVERE, message, error);
        getServer().getPluginManager().disablePlugin(this);
    }

    private static Thread daemon(Runnable runnable, String name) {
        Thread thread = new Thread(runnable, name);
        thread.setDaemon(true);
        return thread;
    }

    private void shutdown(ExecutorService executor, int seconds) {
        if (executor == null) {
            return;
        }
        executor.shutdown();
        try {
            if (!executor.awaitTermination(seconds, TimeUnit.SECONDS)) {
                getLogger().warning("Background tasks did not finish within " + seconds + "s; forcing shutdown.");
                executor.shutdownNow();
            }
        } catch (InterruptedException e) {
            executor.shutdownNow();
            Thread.currentThread().interrupt();
        }
    }

    private void register(String name, CommandExecutor executor) {
        PluginCommand command = getCommand(name);
        if (command == null) {
            getLogger().severe("Command '" + name + "' is missing from plugin.yml");
            return;
        }
        command.setExecutor(executor);
        if (executor instanceof TabCompleter completer) {
            command.setTabCompleter(completer);
        }
    }

    // ------------------------------------------------------------------ accessors used by the rest of the plugin

    public Configs configs() {
        return configs;
    }

    public void setConfigs(Configs configs) {
        this.configs = configs;
    }

    public ConfigManager configManager() {
        return configManager;
    }

    public OrderRepository repository() {
        return repository;
    }

    public CouponRepository coupons() {
        return repository;
    }

    public WalletRepository wallets() {
        return repository;
    }

    public PaymentRegistry payments() {
        return payments;
    }

    public QrService qr() {
        return qr;
    }

    public DeliveryService delivery() {
        return delivery;
    }

    public OrderService orderService() {
        return orderService;
    }

    public CouponService couponService() {
        return couponService;
    }

    public WalletService walletService() {
        return walletService;
    }

    public Notifier notifier() {
        return notifier;
    }

    public Integrations integrations() {
        return integrations;
    }

    public MenuManager menus() {
        return menus;
    }

    public int pendingCount() {
        return pendingCount;
    }

    public void setPendingCount(int count) {
        this.pendingCount = count;
    }

    /** Runs a task on the main thread (next tick). Ignored while the plugin is shutting down. */
    public void sync(Runnable task) {
        if (isEnabled()) {
            Bukkit.getScheduler().runTask(this, task);
        }
    }

    public void syncLater(Runnable task, long ticks) {
        if (isEnabled()) {
            Bukkit.getScheduler().runTaskLater(this, task, ticks);
        }
    }

    /** Runs a file-IO task on the single background IO thread. */
    public void io(Runnable task) {
        ExecutorService executor = ioExecutor;
        if (executor != null && !executor.isShutdown()) {
            executor.execute(task);
        }
    }

    public void databaseError(CommandSender who, Throwable error) {
        getLogger().log(Level.SEVERE, "Database operation failed", error);
        if (who != null) {
            configs.messages().send(who, "database-error");
        }
    }

    public void databaseError(com.jstore.service.Actor who, Throwable error) {
        getLogger().log(Level.SEVERE, "Database operation failed", error);
        if (who != null) {
            who.send("database-error");
        }
    }

    /** Sends a message to every online player with the permission and logs it to the console. */
    public void broadcast(String permission, String key, Ph ph) {
        Messages messages = configs.messages();
        for (String line : messages.lines(key, ph)) {
            getLogger().info(Text.strip(line));
        }
        for (Player player : Bukkit.getOnlinePlayers()) {
            if (player.hasPermission(permission)) {
                messages.send(player, key, ph);
            }
        }
    }

    /** Reloads every configuration file. On any error the previous configuration stays active. */
    public boolean reload(CommandSender sender, boolean verbose) {
        Configs before = configs;
        try {
            ConfigManager.Loaded loaded = configManager.load();
            configs = loaded.configs();
            loaded.warnings().forEach(warning -> getLogger().warning(warning));
            if (!before.settings().databaseFile().equals(configs.settings().databaseFile())) {
                getLogger().warning("database settings changed; they only apply after a server restart.");
            }
            qr.reload();
            menus.closeAll();
            configs.messages().send(sender, "reload-success");
            if (!loaded.warnings().isEmpty()) {
                configs.messages().send(sender, "reload-warnings", new Ph().put("count", loaded.warnings().size()));
                if (verbose) {
                    for (String warning : loaded.warnings()) {
                        sender.sendMessage("\u00a7e - " + warning);
                    }
                }
            } else if (verbose) {
                configs.messages().send(sender, "check-no-errors");
            }
            return true;
        } catch (ConfigException e) {
            getLogger().log(Level.SEVERE, "Reload failed, keeping the previous configuration: " + e.getMessage(),
                    e.getCause());
            before.messages().send(sender, "reload-failed", new Ph().put("error", e.getMessage()));
            return false;
        }
    }

    public boolean reload(CommandSender sender) {
        return reload(sender, false);
    }
}

package com.jstore.database;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.logging.Level;
import java.util.logging.Logger;

public final class SqliteProvider implements DatabaseProvider {
    private static final int SCHEMA_VERSION = 2;

    private static final String ORDERS = "CREATE TABLE IF NOT EXISTS orders ("
            + "id INTEGER PRIMARY KEY AUTOINCREMENT,"
            + "player_uuid TEXT NOT NULL,"
            + "player_name TEXT NOT NULL,"
            + "recipient_uuid TEXT,"
            + "recipient_name TEXT,"
            + "kind TEXT NOT NULL DEFAULT 'PURCHASE',"
            + "product_id TEXT NOT NULL,"
            + "category_id TEXT NOT NULL,"
            + "product_name TEXT NOT NULL,"
            + "price REAL NOT NULL,"
            + "original_price REAL,"
            + "discount REAL NOT NULL DEFAULT 0,"
            + "coupon_code TEXT,"
            + "created_at INTEGER NOT NULL,"
            + "status TEXT NOT NULL,"
            + "payment_method TEXT NOT NULL DEFAULT 'manual',"
            + "payment_reference TEXT,"
            + "processed_at INTEGER,"
            + "admin_name TEXT,"
            + "reject_reason TEXT,"
            + "delivery_status TEXT NOT NULL DEFAULT 'NOT_STARTED',"
            + "commands_done INTEGER NOT NULL DEFAULT 0,"
            + "delivery_error TEXT,"
            + "delivered_at INTEGER,"
            + "refunded_at INTEGER)";

    private static final String[] OTHER_TABLES = {
            "CREATE TABLE IF NOT EXISTS wallets (player_uuid TEXT PRIMARY KEY, balance_cents INTEGER NOT NULL DEFAULT 0, "
                    + "updated_at INTEGER NOT NULL)",
            "CREATE TABLE IF NOT EXISTS wallet_ledger (id INTEGER PRIMARY KEY AUTOINCREMENT, player_uuid TEXT NOT NULL, "
                    + "delta_cents INTEGER NOT NULL, balance_after INTEGER NOT NULL, reason TEXT NOT NULL, "
                    + "order_id INTEGER, actor TEXT, created_at INTEGER NOT NULL)",
            "CREATE TABLE IF NOT EXISTS coupons (code TEXT PRIMARY KEY, coupon_type TEXT NOT NULL, "
                    + "coupon_value REAL NOT NULL, max_uses INTEGER NOT NULL DEFAULT 0, uses INTEGER NOT NULL DEFAULT 0, "
                    + "per_player INTEGER NOT NULL DEFAULT 0, expires_at INTEGER, category_id TEXT, product_ref TEXT, "
                    + "enabled INTEGER NOT NULL DEFAULT 1, created_by TEXT, created_at INTEGER NOT NULL, "
                    + "creator_name TEXT, commission_percent REAL NOT NULL DEFAULT 0)",
            "CREATE TABLE IF NOT EXISTS coupon_uses (id INTEGER PRIMARY KEY AUTOINCREMENT, code TEXT NOT NULL, "
                    + "player_uuid TEXT NOT NULL, order_id INTEGER NOT NULL)",
            "CREATE TABLE IF NOT EXISTS notifications (id INTEGER PRIMARY KEY AUTOINCREMENT, player_uuid TEXT NOT NULL, "
                    + "type TEXT NOT NULL, order_id INTEGER NOT NULL, created_at INTEGER NOT NULL)",
            "CREATE TABLE IF NOT EXISTS subscriptions (id INTEGER PRIMARY KEY AUTOINCREMENT, order_id INTEGER NOT NULL, "
                    + "recipient_uuid TEXT NOT NULL, recipient_name TEXT NOT NULL, category_id TEXT NOT NULL, "
                    + "product_id TEXT NOT NULL, product_name TEXT NOT NULL, expires_at INTEGER NOT NULL, "
                    + "status TEXT NOT NULL, reminded INTEGER NOT NULL DEFAULT 0, created_at INTEGER NOT NULL)",
            "CREATE TABLE IF NOT EXISTS loyalty_awards (player_uuid TEXT NOT NULL, tier TEXT NOT NULL, "
                    + "awarded_at INTEGER NOT NULL, PRIMARY KEY (player_uuid, tier))"
    };

    private static final String[] INDEXES = {
            "CREATE INDEX IF NOT EXISTS idx_orders_player ON orders(player_uuid)",
            "CREATE INDEX IF NOT EXISTS idx_orders_recipient ON orders(recipient_uuid)",
            "CREATE INDEX IF NOT EXISTS idx_orders_status ON orders(status)",
            "CREATE INDEX IF NOT EXISTS idx_orders_reference ON orders(payment_reference)",
            "CREATE INDEX IF NOT EXISTS idx_ledger_player ON wallet_ledger(player_uuid)",
            "CREATE INDEX IF NOT EXISTS idx_coupon_uses_code ON coupon_uses(code)",
            "CREATE INDEX IF NOT EXISTS idx_coupon_uses_order ON coupon_uses(order_id)",
            "CREATE INDEX IF NOT EXISTS idx_notifications_player ON notifications(player_uuid)",
            "CREATE INDEX IF NOT EXISTS idx_subscriptions_status ON subscriptions(status, expires_at)"
    };

    private final File file;
    private final Logger logger;
    private Connection connection;

    public SqliteProvider(File file, Logger logger) {
        this.file = file;
        this.logger = logger;
    }

    @Override
    public synchronized void init() throws SQLException {
        File parent = file.getAbsoluteFile().getParentFile();
        if (parent != null) {
            parent.mkdirs();
        }
        try {
            Class.forName("org.sqlite.JDBC");
        } catch (ClassNotFoundException e) {
            throw new SQLException("SQLite JDBC driver not found", e);
        }
        connection = DriverManager.getConnection("jdbc:sqlite:" + file.getAbsolutePath());
        try (Statement st = connection.createStatement()) {
            st.execute("PRAGMA journal_mode=WAL");
            st.execute("PRAGMA synchronous=FULL");
            st.execute("PRAGMA busy_timeout=5000");
        }
        boolean hasOrders = tableExists("orders");
        int version = userVersion();
        if (hasOrders && version < SCHEMA_VERSION) {
            backupBeforeUpgrade(version);
        }
        try (Statement st = connection.createStatement()) {
            st.execute(ORDERS);
            if (hasOrders && version < 2) {
                upgradeV1ToV2(st);
            }
            for (String sql : OTHER_TABLES) {
                st.execute(sql);
            }
            for (String sql : INDEXES) {
                st.execute(sql);
            }
            st.execute("PRAGMA user_version = " + SCHEMA_VERSION);
        }
    }

    private boolean tableExists(String name) throws SQLException {
        try (PreparedStatement ps = connection.prepareStatement(
                "SELECT COUNT(*) FROM sqlite_master WHERE type = 'table' AND name = ?")) {
            ps.setString(1, name);
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next() && rs.getInt(1) > 0;
            }
        }
    }

    private int userVersion() throws SQLException {
        try (Statement st = connection.createStatement(); ResultSet rs = st.executeQuery("PRAGMA user_version")) {
            return rs.next() ? rs.getInt(1) : 0;
        }
    }

    private void backupBeforeUpgrade(int fromVersion) throws SQLException {
        Path target = file.toPath().resolveSibling(file.getName() + ".bak-v" + fromVersion);
        if (Files.exists(target)) {
            return;
        }
        try (Statement st = connection.createStatement()) {
            st.execute("PRAGMA wal_checkpoint(TRUNCATE)");
        }
        try {
            Files.copy(file.toPath(), target);
            logger.info("Database upgrade: a backup of the old database was saved as " + target.getFileName());
        } catch (IOException e) {
            throw new SQLException("Could not back up the database before upgrading: " + e.getMessage(), e);
        }
    }

    /** Adds the gift/coupon/refund columns introduced in 0.3.0 to an existing 0.2.0 orders table. */
    private void upgradeV1ToV2(Statement st) throws SQLException {
        logger.info("Upgrading the database to schema version 2 ...");
        st.execute("BEGIN");
        try {
            String[] alters = {
                    "ALTER TABLE orders ADD COLUMN recipient_uuid TEXT",
                    "ALTER TABLE orders ADD COLUMN recipient_name TEXT",
                    "ALTER TABLE orders ADD COLUMN kind TEXT NOT NULL DEFAULT 'PURCHASE'",
                    "ALTER TABLE orders ADD COLUMN original_price REAL",
                    "ALTER TABLE orders ADD COLUMN discount REAL NOT NULL DEFAULT 0",
                    "ALTER TABLE orders ADD COLUMN coupon_code TEXT",
                    "ALTER TABLE orders ADD COLUMN reject_reason TEXT",
                    "ALTER TABLE orders ADD COLUMN refunded_at INTEGER"
            };
            for (String sql : alters) {
                st.execute(sql);
            }
            st.execute("UPDATE orders SET recipient_uuid = player_uuid, recipient_name = player_name, "
                    + "original_price = price");
            st.execute("COMMIT");
        } catch (SQLException e) {
            st.execute("ROLLBACK");
            throw e;
        }
    }

    @Override
    public synchronized Connection connection() throws SQLException {
        if (connection == null || connection.isClosed()) {
            init();
        }
        return connection;
    }

    @Override
    public String name() {
        return "sqlite";
    }

    @Override
    public boolean supportsBackup() {
        return true;
    }

    @Override
    public synchronized void backup(Path target) throws SQLException {
        Connection c = connection();
        try {
            Files.deleteIfExists(target);
        } catch (IOException e) {
            throw new SQLException("Could not prepare the backup file: " + e.getMessage(), e);
        }
        try (PreparedStatement ps = c.prepareStatement("VACUUM INTO ?")) {
            ps.setString(1, target.toAbsolutePath().toString());
            ps.execute();
        }
    }

    @Override
    public synchronized void close() {
        if (connection != null) {
            try {
                connection.close();
            } catch (SQLException e) {
                logger.log(Level.WARNING, "Error while closing the SQLite connection", e);
            }
            connection = null;
        }
    }
}

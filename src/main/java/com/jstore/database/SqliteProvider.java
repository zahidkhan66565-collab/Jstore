package com.jstore.database;

import java.io.File;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.logging.Level;
import java.util.logging.Logger;

public final class SqliteProvider implements DatabaseProvider {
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
            st.execute("CREATE TABLE IF NOT EXISTS orders ("
                    + "id INTEGER PRIMARY KEY AUTOINCREMENT,"
                    + "player_uuid TEXT NOT NULL,"
                    + "player_name TEXT NOT NULL,"
                    + "product_id TEXT NOT NULL,"
                    + "category_id TEXT NOT NULL,"
                    + "product_name TEXT NOT NULL,"
                    + "price REAL NOT NULL,"
                    + "created_at INTEGER NOT NULL,"
                    + "status TEXT NOT NULL,"
                    + "payment_method TEXT NOT NULL DEFAULT 'manual',"
                    + "payment_reference TEXT,"
                    + "processed_at INTEGER,"
                    + "admin_name TEXT,"
                    + "delivery_status TEXT NOT NULL DEFAULT 'NOT_STARTED',"
                    + "commands_done INTEGER NOT NULL DEFAULT 0,"
                    + "delivery_error TEXT,"
                    + "delivered_at INTEGER)");
            st.execute("CREATE INDEX IF NOT EXISTS idx_orders_player ON orders(player_uuid)");
            st.execute("CREATE INDEX IF NOT EXISTS idx_orders_status ON orders(status)");
            st.execute("CREATE INDEX IF NOT EXISTS idx_orders_reference ON orders(payment_reference)");
            st.execute("PRAGMA user_version = 1");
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

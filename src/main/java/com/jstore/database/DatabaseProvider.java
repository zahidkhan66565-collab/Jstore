package com.jstore.database;

import java.sql.Connection;
import java.sql.SQLException;

/**
 * Source of JDBC connections. SQLite is the only implementation today; a MySQL/MariaDB provider can be added
 * later (connection pool + its own CREATE TABLE statements) without touching the repository callers.
 */
public interface DatabaseProvider extends AutoCloseable {

    /** Opens the database and creates the schema if needed. */
    void init() throws SQLException;

    /** Connection to use; for SQLite this is a single shared connection used from one thread only. */
    Connection connection() throws SQLException;

    String name();

    @Override
    void close();
}

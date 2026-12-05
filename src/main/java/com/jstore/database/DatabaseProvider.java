package com.jstore.database;

import java.nio.file.Path;
import java.sql.Connection;
import java.sql.SQLException;

/**
 * Source of JDBC connections. SQLite is the only implementation today; a MySQL/MariaDB provider can be added
 * later (connection + its own CREATE TABLE statements) because {@link SqlRepository} only uses plain SQL.
 */
public interface DatabaseProvider extends AutoCloseable {

    /** Opens the database, creates the schema and upgrades older schemas. */
    void init() throws SQLException;

    /** Connection to use; for SQLite this is a single shared connection used from one thread only. */
    Connection connection() throws SQLException;

    String name();

    boolean supportsBackup();

    /** Writes a consistent copy of the database to {@code target} (which must not exist yet). */
    default void backup(Path target) throws SQLException {
        throw new SQLException("Backups are not supported by the " + name() + " provider");
    }

    @Override
    void close();
}

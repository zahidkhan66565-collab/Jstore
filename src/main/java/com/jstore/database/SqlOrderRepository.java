package com.jstore.database;

import com.jstore.model.DeliveryStatus;
import com.jstore.model.Order;
import com.jstore.model.OrderStatus;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.concurrent.Executor;
import java.util.logging.Level;
import java.util.logging.Logger;

/**
 * Plain-JDBC implementation of {@link OrderRepository}. It only uses standard SQL, so a MySQL/MariaDB
 * {@link DatabaseProvider} can reuse it. State changes are single conditional UPDATE statements
 * ("... WHERE id = ? AND status = 'PENDING'") inside a transaction, so two approvals can never both win.
 */
public final class SqlOrderRepository implements OrderRepository {

    @FunctionalInterface
    private interface SqlCall<T> {
        T run(Connection connection) throws SQLException;
    }

    private final DatabaseProvider provider;
    private final Executor executor;
    private final Logger logger;

    public SqlOrderRepository(DatabaseProvider provider, Executor executor, Logger logger) {
        this.provider = provider;
        this.executor = executor;
        this.logger = logger;
    }

    /** Opens the database and creates the tables on the database thread. */
    public CompletableFuture<Void> initialize() {
        return CompletableFuture.runAsync(() -> {
            try {
                provider.init();
            } catch (SQLException e) {
                logger.log(Level.SEVERE, "Could not initialise the database", e);
                throw new CompletionException(e);
            }
        }, executor);
    }

    // ------------------------------------------------------------------ plumbing

    private <T> CompletableFuture<T> async(SqlCall<T> call) {
        return CompletableFuture.supplyAsync(() -> {
            try {
                return call.run(provider.connection());
            } catch (SQLException e) {
                logger.log(Level.SEVERE, "Database error: " + e.getMessage(), e);
                throw new CompletionException(e);
            }
        }, executor);
    }

    private static <T> T inTransaction(Connection connection, SqlCall<T> body) throws SQLException {
        boolean previous = connection.getAutoCommit();
        connection.setAutoCommit(false);
        try {
            T result = body.run(connection);
            connection.commit();
            return result;
        } catch (SQLException | RuntimeException e) {
            try {
                connection.rollback();
            } catch (SQLException rollbackError) {
                e.addSuppressed(rollbackError);
            }
            throw e;
        } finally {
            connection.setAutoCommit(previous);
        }
    }

    private static void bind(PreparedStatement ps, Object... params) throws SQLException {
        for (int i = 0; i < params.length; i++) {
            ps.setObject(i + 1, params[i]);
        }
    }

    private static int update(Connection c, String sql, Object... params) throws SQLException {
        try (PreparedStatement ps = c.prepareStatement(sql)) {
            bind(ps, params);
            return ps.executeUpdate();
        }
    }

    private static int count(Connection c, String sql, Object... params) throws SQLException {
        try (PreparedStatement ps = c.prepareStatement(sql)) {
            bind(ps, params);
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next() ? rs.getInt(1) : 0;
            }
        }
    }

    private static Optional<Order> fetch(Connection c, int id) throws SQLException {
        try (PreparedStatement ps = c.prepareStatement("SELECT * FROM orders WHERE id = ?")) {
            ps.setInt(1, id);
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next() ? Optional.of(map(rs)) : Optional.empty();
            }
        }
    }

    private static Long nullableLong(ResultSet rs, String column) throws SQLException {
        long value = rs.getLong(column);
        return rs.wasNull() ? null : value;
    }

    private static Order map(ResultSet rs) throws SQLException {
        return new Order(
                rs.getInt("id"),
                UUID.fromString(rs.getString("player_uuid")),
                rs.getString("player_name"),
                rs.getString("product_id"),
                rs.getString("category_id"),
                rs.getString("product_name"),
                rs.getDouble("price"),
                rs.getLong("created_at"),
                OrderStatus.valueOf(rs.getString("status")),
                rs.getString("payment_method"),
                rs.getString("payment_reference"),
                nullableLong(rs, "processed_at"),
                rs.getString("admin_name"),
                DeliveryStatus.valueOf(rs.getString("delivery_status")),
                rs.getInt("commands_done"),
                rs.getString("delivery_error"),
                nullableLong(rs, "delivered_at"));
    }

    private static Transition result(Connection c, int id, int updatedRows) throws SQLException {
        Optional<Order> order = fetch(c, id);
        if (order.isEmpty()) {
            return new Transition(Transition.Outcome.NOT_FOUND, null);
        }
        return new Transition(updatedRows == 1 ? Transition.Outcome.SUCCESS : Transition.Outcome.WRONG_STATE,
                order.get());
    }

    // ------------------------------------------------------------------ operations

    @Override
    public CompletableFuture<CreateResult> createOrder(NewOrder o, int maxPendingPerPlayer) {
        return async(c -> inTransaction(c, tx -> {
            int pending = count(tx, "SELECT COUNT(*) FROM orders WHERE player_uuid = ? AND status = 'PENDING'",
                    o.playerUuid().toString());
            if (pending >= maxPendingPerPlayer) {
                return new CreateResult(null, true);
            }
            long id;
            try (PreparedStatement ps = tx.prepareStatement(
                    "INSERT INTO orders (player_uuid, player_name, product_id, category_id, product_name, price, "
                            + "created_at, status, payment_method) VALUES (?, ?, ?, ?, ?, ?, ?, 'PENDING', ?)",
                    Statement.RETURN_GENERATED_KEYS)) {
                bind(ps, o.playerUuid().toString(), o.playerName(), o.productId(), o.categoryId(), o.productName(),
                        o.price(), o.createdAt(), o.paymentMethod());
                ps.executeUpdate();
                try (ResultSet keys = ps.getGeneratedKeys()) {
                    if (!keys.next()) {
                        throw new SQLException("The database did not return the new order id");
                    }
                    id = keys.getLong(1);
                }
            }
            Order created = fetch(tx, (int) id).orElseThrow(() -> new SQLException("New order vanished"));
            return new CreateResult(created, false);
        }));
    }

    @Override
    public CompletableFuture<Optional<Order>> find(int id) {
        return async(c -> fetch(c, id));
    }

    @Override
    public CompletableFuture<OrderPage> list(OrderQuery q) {
        return async(c -> {
            StringBuilder where = new StringBuilder(" WHERE 1 = 1");
            List<Object> params = new ArrayList<>();
            if (q.player() != null) {
                where.append(" AND player_uuid = ?");
                params.add(q.player().toString());
            }
            if (q.status() != null) {
                where.append(" AND status = ?");
                params.add(q.status().name());
            }
            int total = count(c, "SELECT COUNT(*) FROM orders" + where, params.toArray());

            List<Object> pageParams = new ArrayList<>(params);
            pageParams.add(q.limit());
            pageParams.add(q.offset());
            List<Order> orders = new ArrayList<>();
            try (PreparedStatement ps = c.prepareStatement(
                    "SELECT * FROM orders" + where + " ORDER BY id DESC LIMIT ? OFFSET ?")) {
                bind(ps, pageParams.toArray());
                try (ResultSet rs = ps.executeQuery()) {
                    while (rs.next()) {
                        orders.add(map(rs));
                    }
                }
            }
            return new OrderPage(orders, total);
        });
    }

    @Override
    public CompletableFuture<Transition> approve(int id, String adminName, long now) {
        return async(c -> inTransaction(c, tx -> {
            int rows = update(tx, "UPDATE orders SET status = 'APPROVED', processed_at = ?, admin_name = ?, "
                    + "delivery_status = 'IN_PROGRESS', commands_done = 0, delivery_error = NULL "
                    + "WHERE id = ? AND status = 'PENDING'", now, adminName, id);
            return result(tx, id, rows);
        }));
    }

    @Override
    public CompletableFuture<Transition> reject(int id, String adminName, long now) {
        return async(c -> inTransaction(c, tx -> {
            int rows = update(tx, "UPDATE orders SET status = 'REJECTED', processed_at = ?, admin_name = ? "
                    + "WHERE id = ? AND status = 'PENDING'", now, adminName, id);
            return result(tx, id, rows);
        }));
    }

    @Override
    public CompletableFuture<Transition> retryDelivery(int id, String adminName) {
        return async(c -> inTransaction(c, tx -> {
            int rows = update(tx, "UPDATE orders SET status = 'APPROVED', delivery_status = 'IN_PROGRESS', "
                    + "delivery_error = NULL, admin_name = ? WHERE id = ? AND status = 'FAILED'", adminName, id);
            return result(tx, id, rows);
        }));
    }

    @Override
    public CompletableFuture<Boolean> recordDeliveryProgress(int id, int commandsDone) {
        return async(c -> update(c, "UPDATE orders SET commands_done = ? WHERE id = ? AND status = 'APPROVED' "
                + "AND delivery_status = 'IN_PROGRESS'", commandsDone, id) == 1);
    }

    @Override
    public CompletableFuture<Boolean> markDelivered(int id, int commandsDone, long now) {
        return async(c -> update(c, "UPDATE orders SET delivery_status = 'DELIVERED', commands_done = ?, "
                + "delivered_at = ?, delivery_error = NULL WHERE id = ? AND status = 'APPROVED' "
                + "AND delivery_status = 'IN_PROGRESS'", commandsDone, now, id) == 1);
    }

    @Override
    public CompletableFuture<Boolean> markDeliveryFailed(int id, int commandsDone, String error) {
        return async(c -> update(c, "UPDATE orders SET status = 'FAILED', delivery_status = 'FAILED', "
                + "commands_done = ?, delivery_error = ? WHERE id = ? AND status = 'APPROVED' "
                + "AND delivery_status = 'IN_PROGRESS'", commandsDone, error, id) == 1);
    }

    @Override
    public CompletableFuture<ReferenceResult> setPaymentReference(int id, UUID player, String reference,
                                                                  boolean rejectDuplicates) {
        return async(c -> inTransaction(c, tx -> {
            Optional<Order> order = fetch(tx, id);
            if (order.isEmpty() || !order.get().playerUuid().equals(player)) {
                return ReferenceResult.NOT_FOUND;
            }
            if (order.get().status() != OrderStatus.PENDING) {
                return ReferenceResult.NOT_PENDING;
            }
            if (rejectDuplicates && count(tx,
                    "SELECT COUNT(*) FROM orders WHERE payment_reference = ? AND id <> ?", reference, id) > 0) {
                return ReferenceResult.DUPLICATE;
            }
            int rows = update(tx, "UPDATE orders SET payment_reference = ? WHERE id = ? AND status = 'PENDING'",
                    reference, id);
            return rows == 1 ? ReferenceResult.SAVED : ReferenceResult.NOT_PENDING;
        }));
    }

    @Override
    public CompletableFuture<List<Order>> recoverInterruptedDeliveries() {
        return async(c -> inTransaction(c, tx -> {
            List<Order> interrupted = new ArrayList<>();
            try (PreparedStatement ps = tx.prepareStatement(
                    "SELECT * FROM orders WHERE status = 'APPROVED' AND delivery_status = 'IN_PROGRESS'");
                 ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    interrupted.add(map(rs));
                }
            }
            List<Order> recovered = new ArrayList<>();
            for (Order o : interrupted) {
                String error = "Delivery was interrupted by a server stop after " + o.commandsDone()
                        + " command(s). Check the player manually, then use /storeadmin retry " + o.id() + ".";
                update(tx, "UPDATE orders SET status = 'FAILED', delivery_status = 'FAILED', delivery_error = ? "
                        + "WHERE id = ? AND status = 'APPROVED' AND delivery_status = 'IN_PROGRESS'", error, o.id());
                fetch(tx, o.id()).ifPresent(recovered::add);
            }
            return recovered;
        }));
    }

    @Override
    public CompletableFuture<Stats> stats() {
        return async(c -> {
            int pending = 0;
            int approved = 0;
            int rejected = 0;
            int failed = 0;
            try (Statement st = c.createStatement();
                 ResultSet rs = st.executeQuery("SELECT status, COUNT(*) FROM orders GROUP BY status")) {
                while (rs.next()) {
                    String status = rs.getString(1);
                    int n = rs.getInt(2);
                    if ("PENDING".equals(status)) {
                        pending = n;
                    } else if ("APPROVED".equals(status)) {
                        approved = n;
                    } else if ("REJECTED".equals(status)) {
                        rejected = n;
                    } else if ("FAILED".equals(status)) {
                        failed = n;
                    }
                }
            }
            int delivered = 0;
            double revenue = 0;
            try (Statement st = c.createStatement();
                 ResultSet rs = st.executeQuery("SELECT COUNT(*), COALESCE(SUM(price), 0) FROM orders "
                         + "WHERE status = 'APPROVED' AND delivery_status = 'DELIVERED'")) {
                if (rs.next()) {
                    delivered = rs.getInt(1);
                    revenue = rs.getDouble(2);
                }
            }
            return new Stats(pending + approved + rejected + failed, pending, approved, rejected, failed,
                    delivered, revenue);
        });
    }

    @Override
    public CompletableFuture<Integer> countPending() {
        return async(c -> count(c, "SELECT COUNT(*) FROM orders WHERE status = 'PENDING'"));
    }
}

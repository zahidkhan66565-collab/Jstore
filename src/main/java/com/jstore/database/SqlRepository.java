package com.jstore.database;

import com.jstore.model.Coupon;
import com.jstore.model.CouponType;
import com.jstore.model.DeliveryStatus;
import com.jstore.model.LedgerEntry;
import com.jstore.model.Order;
import com.jstore.model.OrderKind;
import com.jstore.model.OrderStatus;
import com.jstore.model.Subscription;
import com.jstore.util.Pricing;

import java.nio.file.Path;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.concurrent.Executor;
import java.util.logging.Level;
import java.util.logging.Logger;

/**
 * Plain-JDBC implementation of the repositories. It only uses standard SQL (no SQLite-only syntax apart from the
 * provider's own schema), so a MySQL/MariaDB {@link DatabaseProvider} could reuse it. State changes are single
 * conditional UPDATE statements ("... WHERE id = ? AND status = 'PENDING'") inside a transaction, so two
 * approvals can never both win, and money moves in the same transaction as the order it belongs to.
 */
public final class SqlRepository implements OrderRepository, CouponRepository, WalletRepository {

    @FunctionalInterface
    private interface SqlCall<T> {
        T run(Connection connection) throws SQLException;
    }

    /** Thrown inside a transaction to roll it back and return a specific result. */
    private static final class Abort extends RuntimeException {
        private static final long serialVersionUID = 1L;
        private final transient CreateResult result;

        Abort(CreateResult result) {
            super(null, null, false, false);
            this.result = result;
        }
    }

    private static final String ACTIVE = "('PENDING','APPROVED','FAILED')";

    private final DatabaseProvider provider;
    private final Executor executor;
    private final Logger logger;

    public SqlRepository(DatabaseProvider provider, Executor executor, Logger logger) {
        this.provider = provider;
        this.executor = executor;
        this.logger = logger;
    }

    /** Opens the database and creates/upgrades the tables on the database thread. */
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

    private static Long queryLong(Connection c, String sql, Object... params) throws SQLException {
        try (PreparedStatement ps = c.prepareStatement(sql)) {
            bind(ps, params);
            try (ResultSet rs = ps.executeQuery()) {
                if (!rs.next()) {
                    return null;
                }
                long value = rs.getLong(1);
                return rs.wasNull() ? null : value;
            }
        }
    }

    private static List<Integer> queryIds(Connection c, String sql, Object... params) throws SQLException {
        List<Integer> ids = new ArrayList<>();
        try (PreparedStatement ps = c.prepareStatement(sql)) {
            bind(ps, params);
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    ids.add(rs.getInt(1));
                }
            }
        }
        return ids;
    }

    private static Long nullableLong(ResultSet rs, String column) throws SQLException {
        long value = rs.getLong(column);
        return rs.wasNull() ? null : value;
    }

    private static Optional<Order> fetch(Connection c, int id) throws SQLException {
        try (PreparedStatement ps = c.prepareStatement("SELECT * FROM orders WHERE id = ?")) {
            ps.setInt(1, id);
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next() ? Optional.of(mapOrder(rs)) : Optional.empty();
            }
        }
    }

    private static Order mapOrder(ResultSet rs) throws SQLException {
        UUID buyer = UUID.fromString(rs.getString("player_uuid"));
        String buyerName = rs.getString("player_name");
        String recipientUuid = rs.getString("recipient_uuid");
        String recipientName = rs.getString("recipient_name");
        double price = rs.getDouble("price");
        double original = rs.getDouble("original_price");
        if (rs.wasNull()) {
            original = price;
        }
        return new Order(
                rs.getInt("id"),
                buyer,
                buyerName,
                recipientUuid == null ? buyer : UUID.fromString(recipientUuid),
                recipientName == null ? buyerName : recipientName,
                OrderKind.valueOf(rs.getString("kind")),
                rs.getString("product_id"),
                rs.getString("category_id"),
                rs.getString("product_name"),
                price,
                original,
                rs.getDouble("discount"),
                rs.getString("coupon_code"),
                rs.getLong("created_at"),
                OrderStatus.valueOf(rs.getString("status")),
                rs.getString("payment_method"),
                rs.getString("payment_reference"),
                nullableLong(rs, "processed_at"),
                rs.getString("admin_name"),
                rs.getString("reject_reason"),
                DeliveryStatus.valueOf(rs.getString("delivery_status")),
                rs.getInt("commands_done"),
                rs.getString("delivery_error"),
                nullableLong(rs, "delivered_at"),
                nullableLong(rs, "refunded_at"));
    }

    private static Coupon mapCoupon(ResultSet rs) throws SQLException {
        return new Coupon(
                rs.getString("code"),
                CouponType.valueOf(rs.getString("coupon_type")),
                rs.getDouble("coupon_value"),
                rs.getInt("max_uses"),
                rs.getInt("uses"),
                rs.getInt("per_player"),
                nullableLong(rs, "expires_at"),
                rs.getString("category_id"),
                rs.getString("product_ref"),
                rs.getInt("enabled") != 0,
                rs.getString("created_by"),
                rs.getLong("created_at"),
                rs.getString("creator_name"),
                rs.getDouble("commission_percent"));
    }

    private static Subscription mapSubscription(ResultSet rs) throws SQLException {
        return new Subscription(
                rs.getInt("id"),
                rs.getInt("order_id"),
                UUID.fromString(rs.getString("recipient_uuid")),
                rs.getString("recipient_name"),
                rs.getString("category_id"),
                rs.getString("product_id"),
                rs.getString("product_name"),
                rs.getLong("expires_at"),
                rs.getString("status"),
                rs.getInt("reminded") != 0,
                rs.getLong("created_at"));
    }

    private static Coupon fetchCoupon(Connection c, String code) throws SQLException {
        try (PreparedStatement ps = c.prepareStatement("SELECT * FROM coupons WHERE code = ?")) {
            ps.setString(1, normalise(code));
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next() ? mapCoupon(rs) : null;
            }
        }
    }

    private static String normalise(String code) {
        return code.trim().toUpperCase(Locale.ROOT);
    }

    private static Transition result(Connection c, int id, int updatedRows) throws SQLException {
        Optional<Order> order = fetch(c, id);
        if (order.isEmpty()) {
            return Transition.notFound();
        }
        return new Transition(updatedRows == 1 ? Transition.Outcome.SUCCESS : Transition.Outcome.WRONG_STATE,
                order.get(), null, null);
    }

    /** Gives a coupon use back when the order that held it is rejected, cancelled or expired. */
    private static void releaseCoupon(Connection c, int orderId) throws SQLException {
        String code = null;
        try (PreparedStatement ps = c.prepareStatement("SELECT code FROM coupon_uses WHERE order_id = ?")) {
            ps.setInt(1, orderId);
            try (ResultSet rs = ps.executeQuery()) {
                if (rs.next()) {
                    code = rs.getString(1);
                }
            }
        }
        if (code == null) {
            return;
        }
        update(c, "DELETE FROM coupon_uses WHERE order_id = ?", orderId);
        update(c, "UPDATE coupons SET uses = CASE WHEN uses > 0 THEN uses - 1 ELSE 0 END WHERE code = ?", code);
    }

    private static long walletBalance(Connection c, String uuid) throws SQLException {
        Long balance = queryLong(c, "SELECT balance_cents FROM wallets WHERE player_uuid = ?", uuid);
        return balance == null ? 0 : balance;
    }

    /** @return the new balance, or null if removing money would make the balance negative */
    private static Long adjustWallet(Connection c, String uuid, long delta, String reason, Integer orderId,
                                     String actor, long now) throws SQLException {
        Long existing = queryLong(c, "SELECT balance_cents FROM wallets WHERE player_uuid = ?", uuid);
        long balance = existing == null ? 0 : existing;
        if (balance + delta < 0) {
            return null;
        }
        if (existing == null) {
            update(c, "INSERT INTO wallets (player_uuid, balance_cents, updated_at) VALUES (?, 0, ?)", uuid, now);
        }
        update(c, "UPDATE wallets SET balance_cents = balance_cents + ?, updated_at = ? WHERE player_uuid = ?",
                delta, now, uuid);
        long after = balance + delta;
        update(c, "INSERT INTO wallet_ledger (player_uuid, delta_cents, balance_after, reason, order_id, actor, "
                + "created_at) VALUES (?, ?, ?, ?, ?, ?, ?)", uuid, delta, after, reason, orderId, actor, now);
        return after;
    }

    // ------------------------------------------------------------------ orders

    @Override
    public CompletableFuture<CreateResult> createOrder(NewOrder o) {
        return async(c -> {
            try {
                return inTransaction(c, tx -> doCreate(tx, o));
            } catch (Abort abort) {
                return abort.result;
            }
        });
    }

    private CreateResult doCreate(Connection tx, NewOrder o) throws SQLException {
        boolean wallet = "wallet".equals(o.paymentMethod());
        String buyer = o.buyerUuid().toString();
        String recipient = o.recipientUuid().toString();
        long now = o.createdAt();

        if (!wallet) {
            int pending = count(tx, "SELECT COUNT(*) FROM orders WHERE player_uuid = ? AND status = 'PENDING'", buyer);
            if (pending >= o.maxPending()) {
                throw new Abort(CreateResult.of(CreateResult.Outcome.PENDING_LIMIT));
            }
        }

        if (o.kind() == OrderKind.PURCHASE) {
            if (o.stock() >= 0) {
                int used = count(tx, "SELECT COUNT(*) FROM orders WHERE kind = 'PURCHASE' AND category_id = ? "
                        + "AND product_id = ? AND status IN " + ACTIVE, o.categoryId(), o.productId());
                if (used >= o.stock()) {
                    throw new Abort(CreateResult.of(CreateResult.Outcome.OUT_OF_STOCK));
                }
            }
            if (o.limitPerPlayer() > 0) {
                int used = count(tx, "SELECT COUNT(*) FROM orders WHERE kind = 'PURCHASE' AND category_id = ? "
                        + "AND product_id = ? AND recipient_uuid = ? AND status IN " + ACTIVE,
                        o.categoryId(), o.productId(), recipient);
                if (used >= o.limitPerPlayer()) {
                    throw new Abort(CreateResult.of(CreateResult.Outcome.PLAYER_LIMIT));
                }
            }
            if (o.cooldownSeconds() > 0) {
                Long last = queryLong(tx, "SELECT MAX(created_at) FROM orders WHERE kind = 'PURCHASE' "
                        + "AND category_id = ? AND product_id = ? AND recipient_uuid = ? AND status IN " + ACTIVE,
                        o.categoryId(), o.productId(), recipient);
                long cooldownMillis = o.cooldownSeconds() * 1000;
                if (last != null && now - last < cooldownMillis) {
                    long left = (cooldownMillis - (now - last) + 999) / 1000;
                    throw new Abort(CreateResult.of(CreateResult.Outcome.COOLDOWN, null, left));
                }
            }
        }

        // Coupon: validate first, change nothing yet.
        Coupon coupon = null;
        double discount = 0;
        if (o.couponCode() != null && o.kind() == OrderKind.PURCHASE) {
            coupon = fetchCoupon(tx, o.couponCode());
            if (coupon == null) {
                throw couponProblem("not-found");
            }
            String problem = coupon.problem(now);
            if (problem != null) {
                throw couponProblem(problem);
            }
            if (coupon.categoryId() != null && !coupon.categoryId().equalsIgnoreCase(o.categoryId())) {
                throw couponProblem("not-applicable");
            }
            if (coupon.productRef() != null
                    && !coupon.productRef().equalsIgnoreCase(o.categoryId() + "/" + o.productId())) {
                throw couponProblem("not-applicable");
            }
            if (coupon.perPlayer() > 0) {
                int used = count(tx, "SELECT COUNT(*) FROM coupon_uses WHERE code = ? AND player_uuid = ?",
                        coupon.code(), buyer);
                if (used >= coupon.perPlayer()) {
                    throw couponProblem("player-limit");
                }
            }
            discount = Pricing.discount(coupon, o.basePrice());
        }

        double total = Pricing.round2(Math.max(0, o.basePrice() - discount));
        long cents = Pricing.toCents(total);
        boolean free = o.kind() == OrderKind.PURCHASE && cents == 0;
        boolean autoApprove = wallet || free;
        if (wallet) {
            long balance = walletBalance(tx, buyer);
            if (balance < cents) {
                throw new Abort(CreateResult.of(CreateResult.Outcome.INSUFFICIENT_FUNDS, null, balance));
            }
        }

        // Writes.
        String method = wallet ? "wallet" : (free ? "free" : o.paymentMethod());
        long id;
        try (PreparedStatement ps = tx.prepareStatement(
                "INSERT INTO orders (player_uuid, player_name, recipient_uuid, recipient_name, kind, product_id, "
                        + "category_id, product_name, price, original_price, discount, coupon_code, created_at, "
                        + "status, payment_method, processed_at, admin_name, delivery_status) "
                        + "VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)",
                Statement.RETURN_GENERATED_KEYS)) {
            bind(ps, buyer, o.buyerName(), recipient, o.recipientName(), o.kind().name(), o.productId(),
                    o.categoryId(), o.productName(), total, o.basePrice(), Pricing.round2(discount),
                    coupon == null ? null : coupon.code(), now,
                    autoApprove ? "APPROVED" : "PENDING", method,
                    autoApprove ? now : null,
                    autoApprove ? (wallet ? "WALLET" : "FREE") : null,
                    autoApprove ? "IN_PROGRESS" : "NOT_STARTED");
            ps.executeUpdate();
            try (ResultSet keys = ps.getGeneratedKeys()) {
                if (!keys.next()) {
                    throw new SQLException("The database did not return the new order id");
                }
                id = keys.getLong(1);
            }
        }
        if (wallet && cents > 0) {
            Long after = adjustWallet(tx, buyer, -cents, "PURCHASE", (int) id, "WALLET", now);
            if (after == null) {
                throw new Abort(CreateResult.of(CreateResult.Outcome.INSUFFICIENT_FUNDS, null, walletBalance(tx, buyer)));
            }
        }
        if (coupon != null) {
            int rows = update(tx, "UPDATE coupons SET uses = uses + 1 WHERE code = ? AND (max_uses = 0 OR uses < max_uses)",
                    coupon.code());
            if (rows != 1) {
                throw couponProblem("exhausted");
            }
            update(tx, "INSERT INTO coupon_uses (code, player_uuid, order_id) VALUES (?, ?, ?)",
                    coupon.code(), buyer, (int) id);
        }
        Order created = fetch(tx, (int) id).orElseThrow(() -> new SQLException("New order vanished"));
        return CreateResult.created(created);
    }

    private static Abort couponProblem(String reason) {
        return new Abort(CreateResult.of(CreateResult.Outcome.COUPON_INVALID, reason, 0));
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
                where.append(" AND (player_uuid = ? OR recipient_uuid = ?)");
                params.add(q.player().toString());
                params.add(q.player().toString());
            }
            if (q.playerName() != null) {
                where.append(" AND (LOWER(player_name) = ? OR LOWER(recipient_name) = ?)");
                String lower = q.playerName().toLowerCase(Locale.ROOT);
                params.add(lower);
                params.add(lower);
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
                        orders.add(mapOrder(rs));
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
            Optional<Order> fetched = fetch(tx, id);
            if (fetched.isEmpty()) {
                return Transition.notFound();
            }
            if (rows != 1) {
                return new Transition(Transition.Outcome.WRONG_STATE, fetched.get(), null, null);
            }
            Order order = fetched.get();
            Long balance = null;
            if (order.kind() == OrderKind.TOPUP) {
                // A top-up has nothing to deliver: approving it credits the wallet, in this same transaction.
                balance = adjustWallet(tx, order.recipientUuid().toString(), Pricing.toCents(order.price()),
                        "TOPUP", order.id(), adminName, now);
                update(tx, "UPDATE orders SET delivery_status = 'DELIVERED', delivered_at = ?, commands_done = 0 "
                        + "WHERE id = ?", now, id);
                order = fetch(tx, id).orElse(order);
            }
            return new Transition(Transition.Outcome.SUCCESS, order, null, balance);
        }));
    }

    @Override
    public CompletableFuture<Transition> reject(int id, String adminName, long now, String reason) {
        return async(c -> inTransaction(c, tx -> {
            int rows = update(tx, "UPDATE orders SET status = 'REJECTED', processed_at = ?, admin_name = ?, "
                    + "reject_reason = ? WHERE id = ? AND status = 'PENDING'", now, adminName, reason, id);
            if (rows == 1) {
                releaseCoupon(tx, id);
            }
            return result(tx, id, rows);
        }));
    }

    @Override
    public CompletableFuture<Transition> cancel(int id, UUID buyer, long now) {
        return async(c -> inTransaction(c, tx -> {
            Optional<Order> existing = fetch(tx, id);
            if (existing.isEmpty() || !existing.get().playerUuid().equals(buyer)) {
                return Transition.notFound();
            }
            int rows = update(tx, "UPDATE orders SET status = 'CANCELLED', processed_at = ? "
                    + "WHERE id = ? AND status = 'PENDING' AND player_uuid = ?", now, id, buyer.toString());
            if (rows == 1) {
                releaseCoupon(tx, id);
            }
            return result(tx, id, rows);
        }));
    }

    @Override
    public CompletableFuture<Transition> refund(int id, String adminName, long now, boolean toWallet) {
        return async(c -> inTransaction(c, tx -> {
            Optional<Order> before = fetch(tx, id);
            if (before.isEmpty()) {
                return Transition.notFound();
            }
            int rows = update(tx, "UPDATE orders SET status = 'REFUNDED', refunded_at = ?, admin_name = ? "
                    + "WHERE id = ? AND kind = 'PURCHASE' AND ((status = 'APPROVED' AND delivery_status = 'DELIVERED') "
                    + "OR status = 'FAILED')", now, adminName, id);
            if (rows != 1) {
                return new Transition(Transition.Outcome.WRONG_STATE, before.get(), null, null);
            }
            Order old = before.get();
            Long balance = null;
            long cents = Pricing.toCents(old.price());
            if ((old.paidWithWallet() || toWallet) && cents > 0) {
                balance = adjustWallet(tx, old.playerUuid().toString(), cents, "REFUND", old.id(), adminName, now);
            }
            update(tx, "UPDATE subscriptions SET status = 'CANCELLED' WHERE order_id = ? AND status = 'ACTIVE'", id);
            Order after = fetch(tx, id).orElse(old);
            return new Transition(Transition.Outcome.SUCCESS, after, old.deliveryStatus(), balance);
        }));
    }

    @Override
    public CompletableFuture<Transition> retryDelivery(int id, String adminName) {
        return async(c -> inTransaction(c, tx -> {
            int rows = update(tx, "UPDATE orders SET status = 'APPROVED', delivery_status = 'IN_PROGRESS', "
                    + "delivery_error = NULL, admin_name = ? WHERE id = ? AND status = 'FAILED' AND kind = 'PURCHASE'",
                    adminName, id);
            return result(tx, id, rows);
        }));
    }

    @Override
    public CompletableFuture<List<Order>> expirePending(long createdBefore, long now) {
        return async(c -> inTransaction(c, tx -> {
            List<Order> expired = new ArrayList<>();
            for (int id : queryIds(tx, "SELECT id FROM orders WHERE status = 'PENDING' AND created_at < ?",
                    createdBefore)) {
                int rows = update(tx, "UPDATE orders SET status = 'EXPIRED', processed_at = ? "
                        + "WHERE id = ? AND status = 'PENDING'", now, id);
                if (rows == 1) {
                    releaseCoupon(tx, id);
                    fetch(tx, id).ifPresent(expired::add);
                }
            }
            return expired;
        }));
    }

    @Override
    public CompletableFuture<Boolean> recordDeliveryProgress(int id, int commandsDone) {
        return async(c -> update(c, "UPDATE orders SET commands_done = ? WHERE id = ? AND status = 'APPROVED' "
                + "AND delivery_status = 'IN_PROGRESS'", commandsDone, id) == 1);
    }

    @Override
    public CompletableFuture<Boolean> markDelivered(int id, int commandsDone, long now, long durationSeconds) {
        return async(c -> inTransaction(c, tx -> {
            int rows = update(tx, "UPDATE orders SET delivery_status = 'DELIVERED', commands_done = ?, "
                    + "delivered_at = ?, delivery_error = NULL WHERE id = ? AND status = 'APPROVED' "
                    + "AND delivery_status = 'IN_PROGRESS'", commandsDone, now, id);
            if (rows != 1) {
                return false;
            }
            if (durationSeconds > 0) {
                Order order = fetch(tx, id).orElseThrow(() -> new SQLException("Delivered order vanished"));
                long duration = durationSeconds * 1000;
                String recipient = order.recipientUuid().toString();
                Long existingId = queryLong(tx, "SELECT id FROM subscriptions WHERE recipient_uuid = ? "
                        + "AND category_id = ? AND product_id = ? AND status = 'ACTIVE' ORDER BY id DESC LIMIT 1",
                        recipient, order.categoryId(), order.productId());
                if (existingId != null) {
                    Long currentEnd = queryLong(tx, "SELECT expires_at FROM subscriptions WHERE id = ?", existingId);
                    long base = Math.max(currentEnd == null ? now : currentEnd, now);
                    update(tx, "UPDATE subscriptions SET expires_at = ?, reminded = 0 WHERE id = ?",
                            base + duration, existingId);
                } else {
                    update(tx, "INSERT INTO subscriptions (order_id, recipient_uuid, recipient_name, category_id, "
                            + "product_id, product_name, expires_at, status, reminded, created_at) "
                            + "VALUES (?, ?, ?, ?, ?, ?, ?, 'ACTIVE', 0, ?)", id, recipient, order.recipientName(),
                            order.categoryId(), order.productId(), order.productName(), now + duration, now);
                }
            }
            return true;
        }));
    }

    @Override
    public CompletableFuture<Boolean> markDeliveryFailed(int id, int commandsDone, String error) {
        return async(c -> update(c, "UPDATE orders SET status = 'FAILED', delivery_status = 'FAILED', "
                + "commands_done = ?, delivery_error = ? WHERE id = ? AND status = 'APPROVED' "
                + "AND delivery_status IN ('IN_PROGRESS', 'WAITING')", commandsDone, error, id) == 1);
    }

    @Override
    public CompletableFuture<Boolean> markWaiting(int id) {
        return async(c -> update(c, "UPDATE orders SET delivery_status = 'WAITING' WHERE id = ? "
                + "AND status = 'APPROVED' AND delivery_status = 'IN_PROGRESS'", id) == 1);
    }

    @Override
    public CompletableFuture<List<Order>> claimWaiting(UUID recipient) {
        return async(c -> inTransaction(c, tx -> {
            List<Order> claimed = new ArrayList<>();
            for (int id : queryIds(tx, "SELECT id FROM orders WHERE recipient_uuid = ? AND status = 'APPROVED' "
                    + "AND delivery_status = 'WAITING' ORDER BY id", recipient.toString())) {
                int rows = update(tx, "UPDATE orders SET delivery_status = 'IN_PROGRESS' WHERE id = ? "
                        + "AND status = 'APPROVED' AND delivery_status = 'WAITING'", id);
                if (rows == 1) {
                    fetch(tx, id).ifPresent(claimed::add);
                }
            }
            return claimed;
        }));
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
            List<Order> recovered = new ArrayList<>();
            for (int id : queryIds(tx, "SELECT id FROM orders WHERE status = 'APPROVED' "
                    + "AND delivery_status = 'IN_PROGRESS'")) {
                Optional<Order> order = fetch(tx, id);
                if (order.isEmpty()) {
                    continue;
                }
                String error = "Delivery was interrupted by a server stop after " + order.get().commandsDone()
                        + " command(s). Check the player manually, then use /storeadmin retry " + id + ".";
                update(tx, "UPDATE orders SET status = 'FAILED', delivery_status = 'FAILED', delivery_error = ? "
                        + "WHERE id = ? AND status = 'APPROVED' AND delivery_status = 'IN_PROGRESS'", error, id);
                fetch(tx, id).ifPresent(recovered::add);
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
            int expired = 0;
            int cancelled = 0;
            int refunded = 0;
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
                    } else if ("EXPIRED".equals(status)) {
                        expired = n;
                    } else if ("CANCELLED".equals(status)) {
                        cancelled = n;
                    } else if ("REFUNDED".equals(status)) {
                        refunded = n;
                    }
                }
            }
            int delivered = count(c, "SELECT COUNT(*) FROM orders WHERE status = 'APPROVED' "
                    + "AND delivery_status = 'DELIVERED'");
            double revenue = 0;
            try (Statement st = c.createStatement();
                 ResultSet rs = st.executeQuery("SELECT COALESCE(SUM(price), 0) FROM orders WHERE status = 'APPROVED' "
                         + "AND delivery_status = 'DELIVERED' AND payment_method = 'manual'")) {
                if (rs.next()) {
                    revenue = rs.getDouble(1);
                }
            }
            return new Stats(pending + approved + rejected + failed + expired + cancelled + refunded, pending,
                    approved, rejected, failed, expired, cancelled, refunded, delivered, revenue);
        });
    }

    @Override
    public CompletableFuture<Integer> countPending() {
        return async(c -> count(c, "SELECT COUNT(*) FROM orders WHERE status = 'PENDING'"));
    }

    // ------------------------------------------------------------------ notifications

    @Override
    public CompletableFuture<Void> addNotification(UUID player, String type, int orderId) {
        return async(c -> {
            update(c, "INSERT INTO notifications (player_uuid, type, order_id, created_at) VALUES (?, ?, ?, ?)",
                    player.toString(), type, orderId, System.currentTimeMillis());
            return null;
        });
    }

    @Override
    public CompletableFuture<List<PendingNotification>> takeNotifications(UUID player) {
        return async(c -> inTransaction(c, tx -> {
            List<PendingNotification> out = new ArrayList<>();
            List<Object[]> rows = new ArrayList<>();
            try (PreparedStatement ps = tx.prepareStatement(
                    "SELECT type, order_id FROM notifications WHERE player_uuid = ? ORDER BY id")) {
                ps.setString(1, player.toString());
                try (ResultSet rs = ps.executeQuery()) {
                    while (rs.next()) {
                        rows.add(new Object[]{rs.getString(1), rs.getInt(2)});
                    }
                }
            }
            for (Object[] row : rows) {
                Optional<Order> order = fetch(tx, (Integer) row[1]);
                order.ifPresent(o -> out.add(new PendingNotification((String) row[0], o)));
            }
            update(tx, "DELETE FROM notifications WHERE player_uuid = ?", player.toString());
            return out;
        }));
    }

    // ------------------------------------------------------------------ subscriptions

    @Override
    public CompletableFuture<List<Subscription>> claimEndedSubscriptions(long now) {
        return async(c -> inTransaction(c, tx -> {
            List<Subscription> ended = new ArrayList<>();
            for (int id : queryIds(tx, "SELECT id FROM subscriptions WHERE status = 'ACTIVE' AND expires_at <= ? "
                    + "ORDER BY id", now)) {
                int rows = update(tx, "UPDATE subscriptions SET status = 'EXPIRING' WHERE id = ? AND status = 'ACTIVE'",
                        id);
                if (rows == 1) {
                    try (PreparedStatement ps = tx.prepareStatement("SELECT * FROM subscriptions WHERE id = ?")) {
                        ps.setInt(1, id);
                        try (ResultSet rs = ps.executeQuery()) {
                            if (rs.next()) {
                                ended.add(mapSubscription(rs));
                            }
                        }
                    }
                }
            }
            return ended;
        }));
    }

    @Override
    public CompletableFuture<Void> finishSubscription(int id, boolean success) {
        return async(c -> {
            update(c, "UPDATE subscriptions SET status = ? WHERE id = ? AND status = 'EXPIRING'",
                    success ? "EXPIRED" : "FAILED", id);
            return null;
        });
    }

    @Override
    public CompletableFuture<List<Subscription>> claimReminders(long now, long windowMillis) {
        return async(c -> inTransaction(c, tx -> {
            List<Subscription> due = new ArrayList<>();
            for (int id : queryIds(tx, "SELECT id FROM subscriptions WHERE status = 'ACTIVE' AND reminded = 0 "
                    + "AND expires_at > ? AND expires_at <= ? ORDER BY id", now, now + windowMillis)) {
                int rows = update(tx, "UPDATE subscriptions SET reminded = 1 WHERE id = ? AND reminded = 0", id);
                if (rows == 1) {
                    try (PreparedStatement ps = tx.prepareStatement("SELECT * FROM subscriptions WHERE id = ?")) {
                        ps.setInt(1, id);
                        try (ResultSet rs = ps.executeQuery()) {
                            if (rs.next()) {
                                due.add(mapSubscription(rs));
                            }
                        }
                    }
                }
            }
            return due;
        }));
    }

    @Override
    public CompletableFuture<List<Subscription>> listSubscriptions(String playerName, int limit) {
        return async(c -> {
            List<Subscription> out = new ArrayList<>();
            String sql = "SELECT * FROM subscriptions" + (playerName == null ? "" : " WHERE LOWER(recipient_name) = ?")
                    + " ORDER BY id DESC LIMIT ?";
            try (PreparedStatement ps = c.prepareStatement(sql)) {
                if (playerName == null) {
                    bind(ps, limit);
                } else {
                    bind(ps, playerName.toLowerCase(Locale.ROOT), limit);
                }
                try (ResultSet rs = ps.executeQuery()) {
                    while (rs.next()) {
                        out.add(mapSubscription(rs));
                    }
                }
            }
            return out;
        });
    }

    @Override
    public CompletableFuture<Integer> recoverSubscriptions() {
        return async(c -> update(c, "UPDATE subscriptions SET status = 'FAILED' WHERE status = 'EXPIRING'"));
    }

    // ------------------------------------------------------------------ loyalty

    @Override
    public CompletableFuture<List<String>> claimLoyaltyTiers(UUID buyer, Map<String, Double> thresholds) {
        return async(c -> inTransaction(c, tx -> {
            double spent = 0;
            try (PreparedStatement ps = tx.prepareStatement("SELECT COALESCE(SUM(price), 0) FROM orders "
                    + "WHERE player_uuid = ? AND kind = 'PURCHASE' AND status = 'APPROVED' "
                    + "AND delivery_status = 'DELIVERED'")) {
                ps.setString(1, buyer.toString());
                try (ResultSet rs = ps.executeQuery()) {
                    if (rs.next()) {
                        spent = rs.getDouble(1);
                    }
                }
            }
            List<String> awarded = new ArrayList<>();
            for (Map.Entry<String, Double> tier : thresholds.entrySet()) {
                if (spent + 0.0001 < tier.getValue()) {
                    continue;
                }
                int already = count(tx, "SELECT COUNT(*) FROM loyalty_awards WHERE player_uuid = ? AND tier = ?",
                        buyer.toString(), tier.getKey());
                if (already == 0) {
                    update(tx, "INSERT INTO loyalty_awards (player_uuid, tier, awarded_at) VALUES (?, ?, ?)",
                            buyer.toString(), tier.getKey(), System.currentTimeMillis());
                    awarded.add(tier.getKey());
                }
            }
            return awarded;
        }));
    }

    // ------------------------------------------------------------------ maintenance

    @Override
    public CompletableFuture<Void> backup(Path target) {
        return async(c -> {
            provider.backup(target);
            return null;
        });
    }

    // ------------------------------------------------------------------ coupons

    @Override
    public CompletableFuture<Boolean> createCoupon(Coupon coupon) {
        return async(c -> inTransaction(c, tx -> {
            if (count(tx, "SELECT COUNT(*) FROM coupons WHERE code = ?", normalise(coupon.code())) > 0) {
                return false;
            }
            update(tx, "INSERT INTO coupons (code, coupon_type, coupon_value, max_uses, uses, per_player, expires_at, "
                            + "category_id, product_ref, enabled, created_by, created_at, creator_name, commission_percent) "
                            + "VALUES (?, ?, ?, ?, 0, ?, ?, ?, ?, ?, ?, ?, ?, ?)",
                    normalise(coupon.code()), coupon.type().name(), coupon.value(), coupon.maxUses(), coupon.perPlayer(),
                    coupon.expiresAt(), coupon.categoryId(), coupon.productRef(), coupon.enabled() ? 1 : 0,
                    coupon.createdBy(), coupon.createdAt(), coupon.creatorName(), coupon.commissionPercent());
            return true;
        }));
    }

    @Override
    public CompletableFuture<CouponInfo> getCoupon(String code, UUID player) {
        return async(c -> {
            Coupon coupon = fetchCoupon(c, code);
            if (coupon == null) {
                return null;
            }
            int playerUses = player == null ? 0 : count(c,
                    "SELECT COUNT(*) FROM coupon_uses WHERE code = ? AND player_uuid = ?", coupon.code(),
                    player.toString());
            return new CouponInfo(coupon, playerUses);
        });
    }

    @Override
    public CompletableFuture<List<Coupon>> listCoupons(int limit) {
        return async(c -> {
            List<Coupon> out = new ArrayList<>();
            try (PreparedStatement ps = c.prepareStatement("SELECT * FROM coupons ORDER BY created_at DESC LIMIT ?")) {
                ps.setInt(1, limit);
                try (ResultSet rs = ps.executeQuery()) {
                    while (rs.next()) {
                        out.add(mapCoupon(rs));
                    }
                }
            }
            return out;
        });
    }

    @Override
    public CompletableFuture<Boolean> deleteCoupon(String code) {
        return async(c -> update(c, "DELETE FROM coupons WHERE code = ?", normalise(code)) == 1);
    }

    @Override
    public CompletableFuture<Boolean> setCouponEnabled(String code, boolean enabled) {
        return async(c -> update(c, "UPDATE coupons SET enabled = ? WHERE code = ?", enabled ? 1 : 0,
                normalise(code)) == 1);
    }

    @Override
    public CompletableFuture<CouponReport> couponReport(String code) {
        return async(c -> {
            try (PreparedStatement ps = c.prepareStatement("SELECT COUNT(*), COALESCE(SUM(price), 0) FROM orders "
                    + "WHERE coupon_code = ? AND status = 'APPROVED' AND delivery_status = 'DELIVERED'")) {
                ps.setString(1, normalise(code));
                try (ResultSet rs = ps.executeQuery()) {
                    return rs.next() ? new CouponReport(rs.getInt(1), rs.getDouble(2)) : new CouponReport(0, 0);
                }
            }
        });
    }

    @Override
    public CompletableFuture<Integer> countCoupons() {
        return async(c -> count(c, "SELECT COUNT(*) FROM coupons"));
    }

    // ------------------------------------------------------------------ wallet

    @Override
    public CompletableFuture<Long> balance(UUID player) {
        return async(c -> walletBalance(c, player.toString()));
    }

    @Override
    public CompletableFuture<AdjustResult> adjust(UUID player, long deltaCents, String reason, String actor) {
        return async(c -> inTransaction(c, tx -> {
            Long after = adjustWallet(tx, player.toString(), deltaCents, reason, null, actor,
                    System.currentTimeMillis());
            if (after == null) {
                return new AdjustResult(false, walletBalance(tx, player.toString()));
            }
            return new AdjustResult(true, after);
        }));
    }

    @Override
    public CompletableFuture<List<LedgerEntry>> ledger(UUID player, int limit) {
        return async(c -> {
            List<LedgerEntry> out = new ArrayList<>();
            try (PreparedStatement ps = c.prepareStatement("SELECT delta_cents, balance_after, reason, order_id, actor, "
                    + "created_at FROM wallet_ledger WHERE player_uuid = ? ORDER BY id DESC LIMIT ?")) {
                bind(ps, player.toString(), limit);
                try (ResultSet rs = ps.executeQuery()) {
                    while (rs.next()) {
                        int orderId = rs.getInt(4);
                        Integer order = rs.wasNull() ? null : orderId;
                        out.add(new LedgerEntry(rs.getLong(1), rs.getLong(2), rs.getString(3), order,
                                rs.getString(5), rs.getLong(6)));
                    }
                }
            }
            return out;
        });
    }
}

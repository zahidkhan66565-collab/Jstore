package com.jstore.database;

import com.jstore.model.Coupon;
import com.jstore.model.CouponType;
import com.jstore.model.DeliveryStatus;
import com.jstore.model.Order;
import com.jstore.model.OrderKind;
import com.jstore.model.OrderStatus;
import com.jstore.model.Subscription;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.logging.Logger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Tests the guarantees that matter most: no double approval, no double delivery, money moves with the order. */
class SqlRepositoryTest {
    private static final Logger LOG = Logger.getLogger("test");

    @TempDir
    Path dir;

    private ExecutorService executor;
    private SqliteProvider provider;
    private SqlRepository repo;

    @BeforeEach
    void setUp() throws Exception {
        executor = Executors.newSingleThreadExecutor();
        provider = new SqliteProvider(dir.resolve("test.db").toFile(), LOG);
        repo = new SqlRepository(provider, executor, LOG);
        repo.initialize().get(15, TimeUnit.SECONDS);
    }

    @AfterEach
    void tearDown() throws Exception {
        executor.shutdown();
        executor.awaitTermination(5, TimeUnit.SECONDS);
        provider.close();
    }

    private static <T> T await(CompletableFuture<T> future) throws Exception {
        return future.get(10, TimeUnit.SECONDS);
    }

    private static NewOrder order(UUID buyer, UUID recipient, String method, String coupon, int stock, int limit) {
        return new NewOrder(buyer, "Steve", recipient, recipient.equals(buyer) ? "Steve" : "Alex", OrderKind.PURCHASE,
                "vip", "ranks", "VIP Rank", 100.0, System.currentTimeMillis(), method, coupon, stock, limit, 0, 10);
    }

    private Order create(UUID player) throws Exception {
        CreateResult result = await(repo.createOrder(order(player, player, "manual", null, -1, 0)));
        assertEquals(CreateResult.Outcome.CREATED, result.outcome());
        return result.order();
    }

    private static Coupon coupon(String code, CouponType type, double value, int maxUses) {
        return new Coupon(code, type, value, maxUses, 0, 0, null, null, null, true, "admin", 1L, null, 0);
    }

    @Test
    void createdOrderIsPending() throws Exception {
        Order order = create(UUID.randomUUID());
        assertEquals(OrderStatus.PENDING, order.status());
        assertEquals(DeliveryStatus.NOT_STARTED, order.deliveryStatus());
        assertEquals(100.0, order.price());
        assertTrue(await(repo.find(order.id())).isPresent());
    }

    @Test
    void onlyOneOfTwoConcurrentApprovalsWins() throws Exception {
        Order order = create(UUID.randomUUID());
        CompletableFuture<Transition> a = repo.approve(order.id(), "admin1", 1L);
        CompletableFuture<Transition> b = repo.approve(order.id(), "admin2", 2L);
        List<Transition.Outcome> outcomes = List.of(await(a).outcome(), await(b).outcome());
        assertEquals(1, outcomes.stream().filter(o -> o == Transition.Outcome.SUCCESS).count());
        assertEquals(1, outcomes.stream().filter(o -> o == Transition.Outcome.WRONG_STATE).count());
    }

    @Test
    void rejectedOrderCannotBeApproved() throws Exception {
        Order order = create(UUID.randomUUID());
        assertEquals(Transition.Outcome.SUCCESS, await(repo.reject(order.id(), "admin", 1L, "no payment")).outcome());
        assertEquals(Transition.Outcome.WRONG_STATE, await(repo.approve(order.id(), "admin", 2L)).outcome());
        assertEquals(Transition.Outcome.NOT_FOUND, await(repo.approve(9999, "admin", 2L)).outcome());
        assertEquals("no payment", await(repo.find(order.id())).orElseThrow().rejectReason());
    }

    @Test
    void deliveryIsRecordedExactlyOnce() throws Exception {
        Order order = create(UUID.randomUUID());
        await(repo.approve(order.id(), "admin", 1L));
        assertTrue(await(repo.markDelivered(order.id(), 2, 5L, 0)));
        assertFalse(await(repo.markDelivered(order.id(), 2, 6L, 0)));
        Order stored = await(repo.find(order.id())).orElseThrow();
        assertEquals(OrderStatus.APPROVED, stored.status());
        assertEquals(DeliveryStatus.DELIVERED, stored.deliveryStatus());
        assertEquals("admin", stored.adminName());
    }

    @Test
    void failedDeliveryCanBeRetriedOnce() throws Exception {
        Order order = create(UUID.randomUUID());
        await(repo.approve(order.id(), "admin", 1L));
        assertTrue(await(repo.markDeliveryFailed(order.id(), 1, "boom")));
        Order failed = await(repo.find(order.id())).orElseThrow();
        assertEquals(OrderStatus.FAILED, failed.status());
        assertEquals(1, failed.commandsDone());

        Transition first = await(repo.retryDelivery(order.id(), "admin2"));
        assertEquals(Transition.Outcome.SUCCESS, first.outcome());
        assertEquals(1, first.order().commandsDone());
        assertEquals(Transition.Outcome.WRONG_STATE, await(repo.retryDelivery(order.id(), "admin3")).outcome());
    }

    @Test
    void interruptedDeliveriesBecomeFailedAfterRestart() throws Exception {
        Order order = create(UUID.randomUUID());
        await(repo.approve(order.id(), "admin", 1L));
        await(repo.recordDeliveryProgress(order.id(), 1));
        List<Order> recovered = await(repo.recoverInterruptedDeliveries());
        assertEquals(1, recovered.size());
        assertEquals(OrderStatus.FAILED, recovered.get(0).status());
        assertEquals(1, recovered.get(0).commandsDone());
        assertTrue(await(repo.recoverInterruptedDeliveries()).isEmpty());
    }

    @Test
    void pendingOrderLimitIsEnforced() throws Exception {
        UUID player = UUID.randomUUID();
        NewOrder small = new NewOrder(player, "Steve", player, "Steve", OrderKind.PURCHASE, "vip", "ranks", "VIP", 100,
                1L, "manual", null, -1, 0, 0, 2);
        assertEquals(CreateResult.Outcome.CREATED, await(repo.createOrder(small)).outcome());
        assertEquals(CreateResult.Outcome.CREATED, await(repo.createOrder(small)).outcome());
        assertEquals(CreateResult.Outcome.PENDING_LIMIT, await(repo.createOrder(small)).outcome());
    }

    @Test
    void paymentReferencesAreOwnedAndUnique() throws Exception {
        UUID alice = UUID.randomUUID();
        UUID bob = UUID.randomUUID();
        Order a = create(alice);
        Order b = create(bob);
        assertEquals(ReferenceResult.NOT_FOUND, await(repo.setPaymentReference(a.id(), bob, "UTR12345", true)));
        assertEquals(ReferenceResult.SAVED, await(repo.setPaymentReference(a.id(), alice, "UTR12345", true)));
        assertEquals(ReferenceResult.DUPLICATE, await(repo.setPaymentReference(b.id(), bob, "UTR12345", true)));
        await(repo.approve(a.id(), "admin", 1L));
        assertEquals(ReferenceResult.NOT_PENDING, await(repo.setPaymentReference(a.id(), alice, "OTHER999", true)));
    }

    @Test
    void ordersSurviveReopeningTheDatabase() throws Exception {
        Order order = create(UUID.randomUUID());
        provider.close();
        SqliteProvider reopened = new SqliteProvider(dir.resolve("test.db").toFile(), LOG);
        SqlRepository second = new SqlRepository(reopened, executor, LOG);
        second.initialize().get(15, TimeUnit.SECONDS);
        assertTrue(await(second.find(order.id())).isPresent());
        reopened.close();
    }

    @Test
    void couponDiscountsAndIsGivenBackWhenTheOrderIsRejected() throws Exception {
        assertTrue(await(repo.createCoupon(coupon("SAVE20", CouponType.PERCENT, 20, 1))));
        assertFalse(await(repo.createCoupon(coupon("save20", CouponType.PERCENT, 20, 1))));
        UUID player = UUID.randomUUID();
        CreateResult first = await(repo.createOrder(order(player, player, "manual", "save20", -1, 0)));
        assertEquals(CreateResult.Outcome.CREATED, first.outcome());
        assertEquals(80.0, first.order().price());
        assertEquals(20.0, first.order().discount());
        assertEquals(100.0, first.order().originalPrice());
        assertEquals(1, await(repo.getCoupon("SAVE20", player)).coupon().uses());

        CreateResult second = await(repo.createOrder(order(player, player, "manual", "SAVE20", -1, 0)));
        assertEquals(CreateResult.Outcome.COUPON_INVALID, second.outcome());
        assertEquals("exhausted", second.detail());

        await(repo.reject(first.order().id(), "admin", 2L, null));
        assertEquals(0, await(repo.getCoupon("SAVE20", player)).coupon().uses());
        assertEquals(CreateResult.Outcome.CREATED,
                await(repo.createOrder(order(player, player, "manual", "SAVE20", -1, 0))).outcome());
    }

    @Test
    void walletPaysAtomicallyAndRefundsCredit() throws Exception {
        UUID player = UUID.randomUUID();
        CreateResult poor = await(repo.createOrder(order(player, player, "wallet", null, -1, 0)));
        assertEquals(CreateResult.Outcome.INSUFFICIENT_FUNDS, poor.outcome());

        assertTrue(await(repo.adjust(player, 15000, "ADMIN", "tester")).ok());
        CreateResult paid = await(repo.createOrder(order(player, player, "wallet", null, -1, 0)));
        assertEquals(CreateResult.Outcome.CREATED, paid.outcome());
        assertEquals(OrderStatus.APPROVED, paid.order().status());
        assertEquals(DeliveryStatus.IN_PROGRESS, paid.order().deliveryStatus());
        assertEquals(5000L, await(repo.balance(player)));

        assertTrue(await(repo.markDelivered(paid.order().id(), 1, 5L, 0)));
        Transition refund = await(repo.refund(paid.order().id(), "admin", 6L, false));
        assertEquals(Transition.Outcome.SUCCESS, refund.outcome());
        assertEquals(DeliveryStatus.DELIVERED, refund.beforeDelivery());
        assertEquals(15000L, await(repo.balance(player)));
        assertEquals(Transition.Outcome.WRONG_STATE,
                await(repo.refund(paid.order().id(), "admin", 7L, false)).outcome());
        assertFalse(await(repo.adjust(player, -999999, "ADMIN", "tester")).ok());
    }

    @Test
    void approvingATopUpCreditsTheWalletOnce() throws Exception {
        UUID player = UUID.randomUUID();
        NewOrder topup = new NewOrder(player, "Steve", player, "Steve", OrderKind.TOPUP, "topup", "wallet",
                "Wallet top-up", 50.0, 1L, "manual", null, -1, 0, 0, 5);
        Order order = await(repo.createOrder(topup)).order();
        Transition approved = await(repo.approve(order.id(), "admin", 2L));
        assertEquals(Transition.Outcome.SUCCESS, approved.outcome());
        assertEquals(5000L, approved.balanceCents());
        assertEquals(DeliveryStatus.DELIVERED, approved.order().deliveryStatus());
        assertEquals(Transition.Outcome.WRONG_STATE, await(repo.approve(order.id(), "admin", 3L)).outcome());
        assertEquals(5000L, await(repo.balance(player)));
    }

    @Test
    void giftsLimitTheRecipientAndStockIsCounted() throws Exception {
        UUID buyer = UUID.randomUUID();
        UUID friend = UUID.randomUUID();
        CreateResult gift = await(repo.createOrder(order(buyer, friend, "manual", null, -1, 1)));
        assertEquals(CreateResult.Outcome.CREATED, gift.outcome());
        assertTrue(gift.order().isGift());
        assertEquals(CreateResult.Outcome.PLAYER_LIMIT,
                await(repo.createOrder(order(UUID.randomUUID(), friend, "manual", null, -1, 1))).outcome());
        assertEquals(CreateResult.Outcome.OUT_OF_STOCK,
                await(repo.createOrder(order(UUID.randomUUID(), UUID.randomUUID(), "manual", null, 1, 0))).outcome());
    }

    @Test
    void onlyTheBuyerCanCancelAndOldOrdersExpire() throws Exception {
        UUID buyer = UUID.randomUUID();
        Order order = create(buyer);
        assertEquals(Transition.Outcome.NOT_FOUND, await(repo.cancel(order.id(), UUID.randomUUID(), 1L)).outcome());
        assertEquals(Transition.Outcome.SUCCESS, await(repo.cancel(order.id(), buyer, 1L)).outcome());
        Order old = create(UUID.randomUUID());
        List<Order> expired = await(repo.expirePending(System.currentTimeMillis() + 1000, 5L));
        assertEquals(1, expired.size());
        assertEquals(old.id(), expired.get(0).id());
        assertEquals(OrderStatus.EXPIRED, expired.get(0).status());
    }

    @Test
    void notificationsAreStoredAndTakenOnce() throws Exception {
        UUID player = UUID.randomUUID();
        Order order = create(player);
        await(repo.addNotification(player, "approved", order.id()));
        List<PendingNotification> first = await(repo.takeNotifications(player));
        assertEquals(1, first.size());
        assertEquals("approved", first.get(0).type());
        assertTrue(await(repo.takeNotifications(player)).isEmpty());
    }

    @Test
    void waitingDeliveriesAreClaimedOnce() throws Exception {
        UUID player = UUID.randomUUID();
        Order order = create(player);
        await(repo.approve(order.id(), "admin", 1L));
        assertTrue(await(repo.markWaiting(order.id())));
        assertEquals(1, await(repo.claimWaiting(player)).size());
        assertTrue(await(repo.claimWaiting(player)).isEmpty());
    }

    @Test
    void temporaryProductsCreateAndExtendSubscriptions() throws Exception {
        UUID player = UUID.randomUUID();
        Order first = create(player);
        await(repo.approve(first.id(), "admin", 1L));
        long now = System.currentTimeMillis();
        assertTrue(await(repo.markDelivered(first.id(), 1, now, 3600)));
        Order second = create(player);
        await(repo.approve(second.id(), "admin", 2L));
        assertTrue(await(repo.markDelivered(second.id(), 1, now, 3600)));
        List<Subscription> subs = await(repo.listSubscriptions("steve", 10));
        assertEquals(1, subs.size());
        assertTrue(subs.get(0).expiresAt() >= now + 2 * 3600 * 1000L - 5);

        assertTrue(await(repo.claimEndedSubscriptions(now)).isEmpty());
        assertEquals(1, await(repo.claimEndedSubscriptions(now + 3 * 3600 * 1000L)).size());
        assertTrue(await(repo.claimEndedSubscriptions(now + 3 * 3600 * 1000L)).isEmpty());
    }

    @Test
    void loyaltyTiersAreAwardedOnce() throws Exception {
        UUID player = UUID.randomUUID();
        Order order = create(player);
        await(repo.approve(order.id(), "admin", 1L));
        await(repo.markDelivered(order.id(), 1, 2L, 0));
        Map<String, Double> tiers = Map.of("bronze", 50.0, "gold", 5000.0);
        assertEquals(List.of("bronze"), await(repo.claimLoyaltyTiers(player, tiers)));
        assertTrue(await(repo.claimLoyaltyTiers(player, tiers)).isEmpty());
    }

    @Test
    void statsCountOrdersByStatusAndRevenueIsManualMoney() throws Exception {
        Order a = create(UUID.randomUUID());
        create(UUID.randomUUID());
        await(repo.approve(a.id(), "admin", 1L));
        await(repo.markDelivered(a.id(), 1, 2L, 0));
        Stats stats = await(repo.stats());
        assertEquals(2, stats.total());
        assertEquals(1, stats.pending());
        assertEquals(1, stats.delivered());
        assertEquals(100.0, stats.revenue());
        assertNotNull(stats);
    }
}

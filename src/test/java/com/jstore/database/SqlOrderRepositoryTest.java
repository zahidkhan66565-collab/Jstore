package com.jstore.database;

import com.jstore.model.DeliveryStatus;
import com.jstore.model.Order;
import com.jstore.model.OrderStatus;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.logging.Logger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class SqlOrderRepositoryTest {
    private static final Logger LOG = Logger.getLogger("test");

    @TempDir
    Path dir;

    private ExecutorService executor;
    private SqliteProvider provider;
    private SqlOrderRepository repo;

    @BeforeEach
    void setUp() throws Exception {
        executor = Executors.newSingleThreadExecutor();
        provider = new SqliteProvider(dir.resolve("test.db").toFile(), LOG);
        repo = new SqlOrderRepository(provider, executor, LOG);
        repo.initialize().get(15, TimeUnit.SECONDS);
    }

    @AfterEach
    void tearDown() throws Exception {
        executor.shutdown();
        executor.awaitTermination(5, TimeUnit.SECONDS);
        provider.close();
    }

    private static NewOrder newOrder(UUID player) {
        return new NewOrder(player, "Steve", "vip", "ranks", "VIP Rank", 100, System.currentTimeMillis(), "manual");
    }

    private Order create(UUID player) throws Exception {
        CreateResult result = repo.createOrder(newOrder(player), 10).get(10, TimeUnit.SECONDS);
        assertNotNull(result.order());
        return result.order();
    }

    @Test
    void createdOrderIsPending() throws Exception {
        Order order = create(UUID.randomUUID());
        assertEquals(OrderStatus.PENDING, order.status());
        assertEquals(DeliveryStatus.NOT_STARTED, order.deliveryStatus());
        assertEquals(100, order.price());
        assertTrue(repo.find(order.id()).get(10, TimeUnit.SECONDS).isPresent());
    }

    @Test
    void onlyOneOfTwoConcurrentApprovalsWins() throws Exception {
        Order order = create(UUID.randomUUID());
        CompletableFuture<Transition> a = repo.approve(order.id(), "admin1", 1L);
        CompletableFuture<Transition> b = repo.approve(order.id(), "admin2", 2L);
        List<Transition.Outcome> outcomes = List.of(a.get(10, TimeUnit.SECONDS).outcome(),
                b.get(10, TimeUnit.SECONDS).outcome());
        assertEquals(1, outcomes.stream().filter(o -> o == Transition.Outcome.SUCCESS).count());
        assertEquals(1, outcomes.stream().filter(o -> o == Transition.Outcome.WRONG_STATE).count());
    }

    @Test
    void rejectedOrderCannotBeApproved() throws Exception {
        Order order = create(UUID.randomUUID());
        assertEquals(Transition.Outcome.SUCCESS, repo.reject(order.id(), "admin", 1L).get(10, TimeUnit.SECONDS).outcome());
        assertEquals(Transition.Outcome.WRONG_STATE, repo.approve(order.id(), "admin", 2L).get(10, TimeUnit.SECONDS).outcome());
        assertEquals(Transition.Outcome.NOT_FOUND, repo.approve(9999, "admin", 2L).get(10, TimeUnit.SECONDS).outcome());
    }

    @Test
    void deliveryIsRecordedExactlyOnce() throws Exception {
        Order order = create(UUID.randomUUID());
        repo.approve(order.id(), "admin", 1L).get(10, TimeUnit.SECONDS);
        assertTrue(repo.markDelivered(order.id(), 2, 5L).get(10, TimeUnit.SECONDS));
        assertFalse(repo.markDelivered(order.id(), 2, 6L).get(10, TimeUnit.SECONDS));
        Order stored = repo.find(order.id()).get(10, TimeUnit.SECONDS).orElseThrow();
        assertEquals(OrderStatus.APPROVED, stored.status());
        assertEquals(DeliveryStatus.DELIVERED, stored.deliveryStatus());
        assertEquals("admin", stored.adminName());
    }

    @Test
    void failedDeliveryCanBeRetriedOnce() throws Exception {
        Order order = create(UUID.randomUUID());
        repo.approve(order.id(), "admin", 1L).get(10, TimeUnit.SECONDS);
        assertTrue(repo.markDeliveryFailed(order.id(), 1, "boom").get(10, TimeUnit.SECONDS));
        Order failed = repo.find(order.id()).get(10, TimeUnit.SECONDS).orElseThrow();
        assertEquals(OrderStatus.FAILED, failed.status());
        assertEquals(1, failed.commandsDone());

        Transition first = repo.retryDelivery(order.id(), "admin2").get(10, TimeUnit.SECONDS);
        assertEquals(Transition.Outcome.SUCCESS, first.outcome());
        assertEquals(1, first.order().commandsDone());
        assertEquals(Transition.Outcome.WRONG_STATE,
                repo.retryDelivery(order.id(), "admin3").get(10, TimeUnit.SECONDS).outcome());
    }

    @Test
    void interruptedDeliveriesBecomeFailedAfterRestart() throws Exception {
        Order order = create(UUID.randomUUID());
        repo.approve(order.id(), "admin", 1L).get(10, TimeUnit.SECONDS);
        repo.recordDeliveryProgress(order.id(), 1).get(10, TimeUnit.SECONDS);
        List<Order> recovered = repo.recoverInterruptedDeliveries().get(10, TimeUnit.SECONDS);
        assertEquals(1, recovered.size());
        assertEquals(OrderStatus.FAILED, recovered.get(0).status());
        assertEquals(1, recovered.get(0).commandsDone());
        assertTrue(repo.recoverInterruptedDeliveries().get(10, TimeUnit.SECONDS).isEmpty());
    }

    @Test
    void pendingOrderLimitIsEnforced() throws Exception {
        UUID player = UUID.randomUUID();
        assertNotNull(repo.createOrder(newOrder(player), 2).get(10, TimeUnit.SECONDS).order());
        assertNotNull(repo.createOrder(newOrder(player), 2).get(10, TimeUnit.SECONDS).order());
        CreateResult third = repo.createOrder(newOrder(player), 2).get(10, TimeUnit.SECONDS);
        assertTrue(third.limitReached());
        assertNull(third.order());
    }

    @Test
    void paymentReferencesAreOwnedAndUnique() throws Exception {
        UUID alice = UUID.randomUUID();
        UUID bob = UUID.randomUUID();
        Order a = create(alice);
        Order b = create(bob);
        assertEquals(ReferenceResult.NOT_FOUND, repo.setPaymentReference(a.id(), bob, "UTR12345", true).get(10, TimeUnit.SECONDS));
        assertEquals(ReferenceResult.SAVED, repo.setPaymentReference(a.id(), alice, "UTR12345", true).get(10, TimeUnit.SECONDS));
        assertEquals(ReferenceResult.DUPLICATE, repo.setPaymentReference(b.id(), bob, "UTR12345", true).get(10, TimeUnit.SECONDS));
        repo.approve(a.id(), "admin", 1L).get(10, TimeUnit.SECONDS);
        assertEquals(ReferenceResult.NOT_PENDING, repo.setPaymentReference(a.id(), alice, "OTHER999", true).get(10, TimeUnit.SECONDS));
    }

    @Test
    void ordersSurviveReopeningTheDatabase() throws Exception {
        Order order = create(UUID.randomUUID());
        provider.close();
        SqliteProvider reopened = new SqliteProvider(dir.resolve("test.db").toFile(), LOG);
        SqlOrderRepository second = new SqlOrderRepository(reopened, executor, LOG);
        second.initialize().get(15, TimeUnit.SECONDS);
        assertTrue(second.find(order.id()).get(10, TimeUnit.SECONDS).isPresent());
        reopened.close();
    }

    @Test
    void statsCountOrdersByStatus() throws Exception {
        Order a = create(UUID.randomUUID());
        create(UUID.randomUUID());
        repo.approve(a.id(), "admin", 1L).get(10, TimeUnit.SECONDS);
        repo.markDelivered(a.id(), 1, 2L).get(10, TimeUnit.SECONDS);
        Stats stats = repo.stats().get(10, TimeUnit.SECONDS);
        assertEquals(2, stats.total());
        assertEquals(1, stats.pending());
        assertEquals(1, stats.delivered());
        assertEquals(100.0, stats.revenue());
    }
}

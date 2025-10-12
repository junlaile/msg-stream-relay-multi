package cn.junlaile.msg.stream.relay.multi.protocol.stomp;

import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.*;

class StompTransactionManagerTest {

    @Test
    void commitRunsOperationsSequentially() {
        StompTransactionManager manager = new StompTransactionManager();
        assertTrue(manager.begin("tx1"));

        List<Integer> executionOrder = new ArrayList<>();
        AtomicInteger counter = new AtomicInteger();

        manager.enlist("tx1", new TestOperation(counter, executionOrder));
        manager.enlist("tx1", new TestOperation(counter, executionOrder));

        manager.commit("tx1").toCompletableFuture().join();

        assertEquals(List.of(1, 2), executionOrder);
    }

    @Test
    void abortInvokesRollbackHandlers() {
        StompTransactionManager manager = new StompTransactionManager();
        manager.begin("tx2");

        AtomicInteger aborted = new AtomicInteger();
        manager.enlist("tx2", new StompTransactionManager.TransactionOperation() {
            @Override
            public CompletableFuture<Void> execute() {
                return CompletableFuture.completedFuture(null);
            }

            @Override
            public void onAbort() {
                aborted.incrementAndGet();
            }
        });

        assertTrue(manager.abort("tx2"));
        assertEquals(1, aborted.get());
    }

    @Test
    void commitFailsForUnknownTransaction() {
        StompTransactionManager manager = new StompTransactionManager();
        CompletableFuture<Void> future = manager.commit("missing").toCompletableFuture();
        assertTrue(future.isCompletedExceptionally());
    }

    private static final class TestOperation implements StompTransactionManager.TransactionOperation {
        private final AtomicInteger counter;
        private final List<Integer> executionOrder;

        private TestOperation(AtomicInteger counter, List<Integer> executionOrder) {
            this.counter = counter;
            this.executionOrder = executionOrder;
        }

        @Override
        public CompletableFuture<Void> execute() {
            executionOrder.add(counter.incrementAndGet());
            return CompletableFuture.completedFuture(null);
        }
    }
}


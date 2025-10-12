package cn.junlaile.msg.stream.relay.multi.protocol.stomp;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionStage;
import java.util.concurrent.ConcurrentHashMap;

/**
 * 管理 STOMP 事务，在 COMMIT 前排队延迟操作，在 ABORT 时丢弃这些操作。
 * @author junlaile
 */
public final class StompTransactionManager {

    private final Map<String, Transaction> transactions = new ConcurrentHashMap<>();

    /**
     * 开启一个新的 STOMP 事务。
     *
     * @param transactionId 事务标识符，不能为空
     * @return true 表示事务成功创建，false 表示已存在同名事务
     */
    public boolean begin(String transactionId) {
        Objects.requireNonNull(transactionId, "transactionId");
        Transaction tx = new Transaction();
        return transactions.putIfAbsent(transactionId, tx) == null;
    }

    /**
     * 提交指定事务，依次执行已登记的操作。
     *
     * @param transactionId 事务标识符
     * @return 提交完成的异步阶段
     */
    public CompletionStage<Void> commit(String transactionId) {
        Objects.requireNonNull(transactionId, "transactionId");
        Transaction tx = transactions.remove(transactionId);
        if (tx == null) {
            return CompletableFuture.failedFuture(new IllegalStateException("transaction not found"));
        }
        return tx.commit();
    }

    /**
     * 中止指定事务，并清理已登记的操作。
     *
     * @param transactionId 事务标识符
     * @return true 表示成功中止，false 表示事务不存在
     */
    public boolean abort(String transactionId) {
        Objects.requireNonNull(transactionId, "transactionId");
        Transaction tx = transactions.remove(transactionId);
        if (tx == null) {
            return false;
        }
        tx.abort();
        return true;
    }

    /**
     * 将待执行的操作登记到指定事务中。
     *
     * @param transactionId 事务标识符
     * @param operation 待执行的事务操作
     * @return true 表示登记成功，false 表示事务不存在
     */
    public boolean enlist(String transactionId, TransactionOperation operation) {
        Objects.requireNonNull(transactionId, "transactionId");
        Objects.requireNonNull(operation, "operation");
        Transaction tx = transactions.get(transactionId);
        if (tx == null) {
            return false;
        }
        tx.add(operation);
        return true;
    }

    /**
     * 判断事务是否存在。
     *
     * @param transactionId 事务标识符
     * @return true 表示事务已存在
     */
    public boolean exists(String transactionId) {
        return transactions.containsKey(transactionId);
    }

    /**
     * 清空当前所有事务状态。
     */
    public void clear() {
        transactions.clear();
    }

    private static final class Transaction {
        private final List<TransactionOperation> operations = new ArrayList<>();

        private Transaction() {
        }

        private synchronized void add(TransactionOperation operation) {
            operations.add(operation);
        }

        private CompletionStage<Void> commit() {
            List<TransactionOperation> snapshot;
            synchronized (this) {
                snapshot = new ArrayList<>(operations);
                operations.clear();
            }
            CompletionStage<Void> chain = CompletableFuture.completedFuture(null);
            for (TransactionOperation operation : snapshot) {
                chain = chain.thenCompose(ignored ->
                    operation.execute().thenApply(v -> {
                        operation.afterSuccess();
                        return null;
                    })
                );
            }
            return chain;
        }

        private void abort() {
            List<TransactionOperation> snapshot;
            synchronized (this) {
                snapshot = new ArrayList<>(operations);
                operations.clear();
            }
            snapshot.forEach(TransactionOperation::onAbort);
        }
    }

    @FunctionalInterface
    public interface TransactionOperation {
        /**
         * 执行延迟操作的核心逻辑。
         *
         * @return 操作执行结果的异步完成阶段
         */
        CompletionStage<Void> execute();

        /**
         * 当操作成功完成后回调，用于执行收尾逻辑。
         */
        default void afterSuccess() {
        }

        /**
         * 当事务被中止时回调，用于撤销或清理状态。
         */
        default void onAbort() {
        }
    }
}

package cn.junlaile.msg.stream.relay.multi.protocol.stomp;

import cn.junlaile.msg.stream.relay.multi.protocol.common.Destination;
import cn.junlaile.msg.stream.relay.multi.protocol.common.DestinationParser;
import cn.junlaile.msg.stream.relay.multi.protocol.common.MessageConverter;
import cn.junlaile.msg.stream.relay.multi.rabbit.RabbitMQClientManager;
import cn.junlaile.msg.stream.relay.multi.support.QueueMappingManager;
import cn.junlaile.msg.stream.relay.multi.support.QueueOptions;
import io.vertx.core.buffer.Buffer;
import io.vertx.core.json.JsonObject;
import io.vertx.rabbitmq.RabbitMQConsumer;
import io.vertx.rabbitmq.RabbitMQMessage;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.inject.Inject;
import jakarta.websocket.OnClose;
import jakarta.websocket.OnError;
import jakarta.websocket.OnMessage;
import jakarta.websocket.OnOpen;
import jakarta.websocket.Session;
import jakarta.websocket.server.ServerEndpoint;
import org.jboss.logging.Logger;

import java.io.IOException;
import java.util.*;
import java.util.concurrent.CompletionStage;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentMap;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.atomic.AtomicLong;

/**
 * WebSocket 端点类，实现 STOMP 协议的中继功能，
 * 将客户端消息转发到 RabbitMQ 或其他通道，
 * 处理连接和消息路由
 * @author junlaile
 */
@ServerEndpoint("/ws")
@ApplicationScoped
public class StompRelayEndpoint {

    private static final Logger LOG = Logger.getLogger(StompRelayEndpoint.class);
    private static final AtomicLong MESSAGE_SEQUENCE = new AtomicLong();

    private final ConcurrentMap<String, RelaySession> sessions = new ConcurrentHashMap<>();

    private final RabbitMQClientManager clientManager;
    private final QueueMappingManager queueMappingManager;

    /**
     * 构造 STOMP 中继端点
     *
     * @param clientManager RabbitMQ 客户端管理器，用于管理与 RabbitMQ 的连接和操作
     * @param queueMappingManager 队列映射管理器，用于管理队列映射关系
     */
    @Inject
    public StompRelayEndpoint(RabbitMQClientManager clientManager, QueueMappingManager queueMappingManager) {
        this.clientManager = clientManager;
        this.queueMappingManager = queueMappingManager;
    }

    /**
     * WebSocket 连接建立时的回调方法
     * 创建新的中继会话并记录日志
     *
     * @param session WebSocket 会话对象
     */
    @OnOpen
    public void onOpen(Session session) {
        sessions.put(session.getId(), new RelaySession(session));
        LOG.debugf("Opened STOMP relay session %s", session.getId());
    }

    /**
     * 接收 WebSocket 消息时的回调方法
     * 解析 STOMP 帧并分发到相应的处理器
     *
     * @param session WebSocket 会话对象
     * @param payload 接收到的文本消息内容
     */
    @OnMessage
    public void onMessage(Session session, String payload) {
        RelaySession state = sessions.get(session.getId());
        if (state == null) {
            LOG.warnf("Received message for unknown session %s", session.getId());
            return;
        }
        List<StompFrame> frames;
        try {
            frames = state.decoder.append(payload);
        } catch (IllegalArgumentException e) {
            sendError(state, "malformed frame", e.getMessage());
            closeSession(state);
            return;
        }
        for (StompFrame frame : frames) {
            handleFrame(state, frame);
        }
    }

    /**
     * WebSocket 连接关闭时的回调方法
     * 清理会话资源并记录日志
     *
     * @param session WebSocket 会话对象
     */
    @OnClose
    public void onClose(Session session) {
        RelaySession state = sessions.remove(session.getId());
        if (state != null) {
            state.cleanup(queueMappingManager);
        }
        LOG.debugf("Closed STOMP relay session %s", session.getId());
    }

    /**
     * WebSocket 发生错误时的回调方法
     * 发送错误消息给客户端并关闭会话
     *
     * @param session WebSocket 会话对象
     * @param error 发生的异常
     */
    @OnError
    public void onError(Session session, Throwable error) {
        RelaySession state = sessions.get(session.getId());
        if (state != null) {
            sendError(state, "internal-error", error.getMessage());
            closeSession(state);
        } else {
            LOG.error("WebSocket error without session", error);
        }
    }

    /**
     * 根据 STOMP 帧的命令类型分发到相应的处理方法
     *
     * @param state 中继会话状态对象
     * @param frame 解析后的 STOMP 帧
     */
    private void handleFrame(RelaySession state, StompFrame frame) {
        switch (frame.command().toUpperCase()) {
            case "CONNECT", "STOMP" -> handleConnect(state, frame);
            case "SUBSCRIBE" -> handleSubscribe(state, frame);
            case "UNSUBSCRIBE" -> handleUnsubscribe(state, frame);
            case "SEND" -> handleSend(state, frame);
            case "ACK" -> handleAck(state, frame);
            case "NACK" -> handleNack(state, frame);
            case "BEGIN" -> handleBegin(state, frame);
            case "COMMIT" -> handleCommit(state, frame);
            case "ABORT" -> handleAbort(state, frame);
            case "DISCONNECT" -> handleDisconnect(state, frame);
            default -> sendError(state, "unsupported-command", "Command " + frame.command() + " is not supported");
        }
    }

    /**
     * 处理 CONNECT/STOMP 命令
     * 解析自定义请求头，建立与 RabbitMQ 的连接并向客户端发送 CONNECTED 帧
     *
     * @param state 中继会话状态对象
     * @param frame CONNECT 或 STOMP 命令帧
     */
    private void handleConnect(RelaySession state, StompFrame frame) {
        // 解析自定义请求头
        parseCustomHeaders(state, frame);

        // 建立RabbitMQ连接
        clientManager.ensureConnected().whenComplete((ignored, err) -> {
            if (err != null) {
                LOG.error("RabbitMQ connection failed", err);
                sendError(state, "broker-unavailable", "Unable to connect to RabbitMQ: " + err.getMessage());
                closeSession(state);
                return;
            }
            state.connected = true;
            Map<String, String> headers = new LinkedHashMap<>();
            headers.put("version", Objects.requireNonNullElse(frame.header("accept-version"), "1.2"));
            headers.put("heart-beat", Objects.requireNonNullElse(frame.header("heart-beat"), "0,0"));
            headers.put("server", "quarkus-web-stomp-relay");
            sendFrame(state.session, "CONNECTED", headers, "");
            sendReceiptIfRequested(state, frame);
            LOG.infof("Successfully connected session %s", state.session.getId());
        });
    }

    /**
     * 处理 SUBSCRIBE 命令
     * 为客户端订阅 RabbitMQ 队列或交换机，并创建消费者
     *
     * @param state 中继会话状态对象
     * @param frame SUBSCRIBE 命令帧，包含 destination 和可选的 id 头部
     */
    private void handleSubscribe(RelaySession state, StompFrame frame) {
        if (!state.connected) {
            sendError(state, "not-connected", "CONNECT frame required before SUBSCRIBE");
            return;
        }
        Destination destination = DestinationParser.parse(frame.header("destination"));
        if (destination == null) {
            sendError(state, "invalid-destination", "Supported destinations: /queue/<name> or /exchange/<exchange>/<binding>");
            return;
        }
        final String subscriptionId = Objects.requireNonNullElse(frame.header("id"), destination.original());
        if (state.subscriptions.containsKey(subscriptionId)) {
            sendError(state, "duplicate-subscription", "Subscription id already in use: " + subscriptionId);
            return;
        }

        final Destination initialDestination = destination;
        CompletionStage<RabbitMQConsumer> stage;
        QueueMappingManager.QueueMapping mapping = null;

        if (initialDestination.isQueue()) {
            stage = clientManager.ensureConnected()
                    .thenCompose(ignored -> clientManager.createQueueConsumer(initialDestination.queue()));
        } else {
            // 检查队列模式：broadcast（广播，每个客户端独立队列）或 shared（共享，负载均衡）
            String queueMode = frame.header("x-queue-mode");
            if (queueMode == null) {
                queueMode = frame.header("queue-mode");
            }
            boolean sharedQueue = "shared".equalsIgnoreCase(queueMode) || "load-balance".equalsIgnoreCase(queueMode);

            QueueOptions options;
            String cacheKey;
            if (sharedQueue) {
                options = queueMappingManager.defaultSharedQueueOptions();
                cacheKey = initialDestination.original();
            } else {
                options = queueMappingManager.defaultDynamicQueueOptions();
                String uniqueKey = state.session.getId() + ":" + subscriptionId;
                cacheKey = initialDestination.original() + ":" + uniqueKey;
            }

            mapping = queueMappingManager.resolveQueue(
                cacheKey,
                initialDestination.exchange(),
                initialDestination.routingKey(),
                options
            );

            stage = createExchangeSubscription(state, frame, subscriptionId, initialDestination, mapping);
            destination = initialDestination.withQueue(mapping.queueName());
        }

        Destination finalDestination = destination;
        final QueueMappingManager.QueueMapping finalMapping = mapping;
        stage.whenComplete((consumer, err) -> {
            if (err != null) {
                LOG.errorf(err, "Failed to prepare subscription %s", finalDestination.original());
                sendError(state, "subscription-failed", "Cannot subscribe to destination " + finalDestination.original() + ": " + err.getMessage());
                return;
            }
            consumer.exceptionHandler(t -> {
                LOG.errorf(t, "Consumer error for subscription %s, queue %s", subscriptionId, finalDestination.queue());
                // 尝试重新创建消费者
                if (state.session.isOpen() && state.subscriptions.containsKey(subscriptionId)) {
                    LOG.infof("Attempting to recover subscription %s", subscriptionId);
                    recoverSubscription(state, subscriptionId, finalDestination);
                }
            });
            consumer.handler(msg -> {
                try {
                    forwardMessage(state, subscriptionId, finalDestination.original(), msg);
                } catch (Exception e) {
                    LOG.errorf(e, "Error forwarding message for subscription %s", subscriptionId);
                }
            });
            state.subscriptions.put(subscriptionId,
                new Subscription(consumer, finalDestination, finalDestination.queue(), finalMapping));

            if (finalMapping != null) {
                queueMappingManager.incrementConsumer(finalMapping.cacheKey());
            }

            sendReceiptIfRequested(state, frame);
        });
    }

    /**
     * 为交换机订阅创建队列、绑定并创建消费者
     * 这是交换机订阅的完整流程：确保连接 → 声明队列 → 绑定队列 → 创建消费者
     *
     * @param state 中继会话状态对象
     * @param frame SUBSCRIBE 命令帧
     * @param subscriptionId 订阅标识符
     * @param initialDestination 目标地址对象
     * @param mapping 队列映射信息
     * @return 异步操作结果，成功时返回 RabbitMQ 消费者对象
     */
    private CompletionStage<RabbitMQConsumer> createExchangeSubscription(RelaySession state,
                                                                         StompFrame frame,
                                                                         String subscriptionId,
                                                                         Destination initialDestination,
                                                                         QueueMappingManager.QueueMapping mapping) {
        // 如果是新创建的队列，需要声明并绑定；否则直接创建消费者
        if (mapping.isNew()) {
            return clientManager.ensureConnected()
                    .thenCompose(ignored -> declareQueueForMapping(mapping))
                    .thenCompose(ignored -> bindQueueToExchange(mapping.queueName(), initialDestination))
                    .thenCompose(ignored -> createQueueConsumer(mapping.queueName()));
        } else {
            return clientManager.ensureConnected()
                    .thenCompose(ignored -> createQueueConsumer(mapping.queueName()));
        }
    }

    /**
     * 为队列映射声明队列
     * 队列配置：durable=false, exclusive=false, autoDelete=true
     *
     * @param queueName 队列名称
     * @return 异步操作结果，声明成功时完成
     */
    private CompletionStage<Void> declareQueueForMapping(QueueMappingManager.QueueMapping mapping) {
        QueueOptions options = mapping.options();
        return clientManager.declareQueue(
            mapping.queueName(),
            options.durable(),
            options.exclusive(),
            options.autoDelete()
        );
    }

    /**
     * 将队列绑定到交换机，建立路由规则
     *
     * @param queueName 队列名称
     * @param destination 目标地址对象，包含交换机名称和路由键
     * @return 异步操作结果，绑定成功时完成
     */
    private CompletionStage<Void> bindQueueToExchange(String queueName, Destination destination) {
        return clientManager.bindQueue(
            queueName,
            destination.exchange(),
            destination.routingKey()
        );
    }

    /**
     * 为指定队列创建 RabbitMQ 消费者
     *
     * @param queueName 队列名称
     * @return 异步操作结果，成功时返回消费者对象
     */
    private CompletionStage<RabbitMQConsumer> createQueueConsumer(String queueName) {
        return clientManager.createQueueConsumer(queueName);
    }

    /**
     * 处理 UNSUBSCRIBE 命令
     * 取消客户端的订阅并停止消费消息
     *
     * @param state 中继会话状态对象
     * @param frame UNSUBSCRIBE 命令帧，包含 id 或 subscription 头部
     */
    private void handleUnsubscribe(RelaySession state, StompFrame frame) {
        String subscriptionId = frame.header("id");
        if (subscriptionId == null) {
            subscriptionId = frame.header("subscription");
        }
        if (subscriptionId == null) {
            sendError(state, "missing-subscription-id", "UNSUBSCRIBE requires id or subscription header");
            return;
        }
        Subscription subscription = state.subscriptions.remove(subscriptionId);
        if (subscription == null) {
            sendError(state, "unknown-subscription", "Subscription not found: " + subscriptionId);
            return;
        }
        subscription.consumer.cancel();

        if (subscription.mapping != null) {
            queueMappingManager.decrementConsumer(subscription.mapping.cacheKey());
        }

        sendReceiptIfRequested(state, frame);
    }

    /**
     * 处理 SEND 命令
     * 将客户端消息发布到 RabbitMQ 队列或交换机
     *
     * @param state 中继会话状态对象
     * @param frame SEND 命令帧，包含 destination 头部和消息体
     */
    private void handleSend(RelaySession state, StompFrame frame) {
        if (!state.connected) {
            sendError(state, "not-connected", "CONNECT frame required before SEND");
            return;
        }
        Destination destination = DestinationParser.parse(frame.header("destination"));
        if (destination == null) {
            sendError(state, "invalid-destination", "Supported destinations: /queue/<name> or /exchange/<exchange>/<routing>");
            return;
        }
        final String body = frame.body() == null ? "" : frame.body();
        String transactionId = frame.header("transaction");
        if (transactionId != null) {
            StompTransactionManager.TransactionOperation operation = new StompTransactionManager.TransactionOperation() {
                @Override
                public CompletionStage<Void> execute() {
                    Buffer payload = Buffer.buffer(body);
                    return clientManager.ensureConnected().thenCompose(ignored -> {
                        if (destination.isQueue()) {
                            return clientManager.publish("", destination.queue(), payload);
                        }
                        return clientManager.publish(destination.exchange(), destination.routingKey(), payload);
                    });
                }

                @Override
                public void afterSuccess() {
                    LOG.debugf("Published message to %s via transaction %s", destination.original(), transactionId);
                    sendReceiptIfRequested(state, frame);
                }

                @Override
                public void onAbort() {
                    LOG.debugf("SEND frame aborted for destination %s in transaction %s", destination.original(), transactionId);
                }
            };
            if (!state.transactionManager.enlist(transactionId, operation)) {
                sendError(state, "transaction-not-found", "Transaction " + transactionId + " not found");
            }
            return;
        }

        Buffer payload = Buffer.buffer(body);
        clientManager.ensureConnected()
            .thenCompose(ignored -> destination.isQueue()
                ? clientManager.publish("", destination.queue(), payload)
                : clientManager.publish(destination.exchange(), destination.routingKey(), payload))
            .whenComplete((ignored, err) -> {
                if (err != null) {
                    LOG.errorf(err, "Failed to publish to %s", destination.original());
                    sendError(state, "publish-failed", "Cannot publish to destination " + destination.original() + ": " + err.getMessage());
                    return;
                }
                sendReceiptIfRequested(state, frame);
            });
    }

    /**
     * 处理 ACK 命令
     * 客户端确认消费消息，记录消费确认日志
     *
     * @param state 中继会话状态对象
     * @param frame ACK 命令帧，包含 subscription 和 message-id 头部
     */
    private void handleAck(RelaySession state, StompFrame frame) {
        if (!state.connected) {
            LOG.warnf("Received ACK frame from non-connected session %s", state.session.getId());
            return;
        }

        String subscriptionId = frame.header("subscription");
        String messageId = frame.header("message-id");

        if (subscriptionId == null || messageId == null) {
            LOG.warnf("Received ACK frame without required headers - Session: %s, Subscription: %s, MessageId: %s",
                    state.session.getId(), subscriptionId, messageId);
            return;
        }

        String transactionId = frame.header("transaction");
        Runnable ackLogger = () -> LOG.infof("Frontend acknowledged message - Session: %s, Subscription: %s, MessageId: %s",
                state.session.getId(), subscriptionId, messageId);

        if (transactionId != null) {
            StompTransactionManager.TransactionOperation operation = new StompTransactionManager.TransactionOperation() {
                @Override
                public CompletionStage<Void> execute() {
                    return CompletableFuture.completedFuture(null);
                }

                @Override
                public void afterSuccess() {
                    ackLogger.run();
                    sendReceiptIfRequested(state, frame);
                }

                @Override
                public void onAbort() {
                    LOG.debugf("ACK frame aborted - Session: %s, Subscription: %s, MessageId: %s, Transaction: %s",
                            state.session.getId(), subscriptionId, messageId, transactionId);
                }
            };
            if (!state.transactionManager.enlist(transactionId, operation)) {
                sendError(state, "transaction-not-found", "Transaction " + transactionId + " not found");
            }
            return;
        }

        ackLogger.run();
        sendReceiptIfRequested(state, frame);
    }

    /**
     * 处理 NACK 命令
     * 客户端拒绝消费消息，记录拒绝日志
     *
     * @param state 中继会话状态对象
     * @param frame NACK 命令帧，包含 subscription 和 message-id 头部
     */
    private void handleNack(RelaySession state, StompFrame frame) {
        if (!state.connected) {
            LOG.warnf("Received NACK frame from non-connected session %s", state.session.getId());
            return;
        }

        String subscriptionId = frame.header("subscription");
        String messageId = frame.header("message-id");

        if (subscriptionId == null || messageId == null) {
            LOG.warnf("Received NACK frame without required headers - Session: %s, Subscription: %s, MessageId: %s",
                    state.session.getId(), subscriptionId, messageId);
            return;
        }

        String transactionId = frame.header("transaction");
        Runnable nackLogger = () -> LOG.warnf("Frontend rejected message - Session: %s, Subscription: %s, MessageId: %s",
                state.session.getId(), subscriptionId, messageId);

        if (transactionId != null) {
            StompTransactionManager.TransactionOperation operation = new StompTransactionManager.TransactionOperation() {
                @Override
                public CompletionStage<Void> execute() {
                    return CompletableFuture.completedFuture(null);
                }

                @Override
                public void afterSuccess() {
                    nackLogger.run();
                    sendReceiptIfRequested(state, frame);
                }

                @Override
                public void onAbort() {
                    LOG.debugf("NACK frame aborted - Session: %s, Subscription: %s, MessageId: %s, Transaction: %s",
                            state.session.getId(), subscriptionId, messageId, transactionId);
                }
            };
            if (!state.transactionManager.enlist(transactionId, operation)) {
                sendError(state, "transaction-not-found", "Transaction " + transactionId + " not found");
            }
            return;
        }

        nackLogger.run();
        sendReceiptIfRequested(state, frame);
    }

    private void handleBegin(RelaySession state, StompFrame frame) {
        if (!state.connected) {
            sendError(state, "not-connected", "CONNECT frame required before BEGIN");
            return;
        }
        String transactionId = frame.header("transaction");
        if (transactionId == null || transactionId.isBlank()) {
            sendError(state, "missing-transaction-header", "BEGIN requires transaction header");
            return;
        }
        if (!state.transactionManager.begin(transactionId)) {
            sendError(state, "transaction-already-active", "Transaction already active: " + transactionId);
            return;
        }
        LOG.debugf("Began transaction %s for session %s", transactionId, state.session.getId());
        sendReceiptIfRequested(state, frame);
    }

    private void handleCommit(RelaySession state, StompFrame frame) {
        if (!state.connected) {
            sendError(state, "not-connected", "CONNECT frame required before COMMIT");
            return;
        }
        String transactionId = frame.header("transaction");
        if (transactionId == null || transactionId.isBlank()) {
            sendError(state, "missing-transaction-header", "COMMIT requires transaction header");
            return;
        }
        if (!state.transactionManager.exists(transactionId)) {
            sendError(state, "transaction-not-found", "Transaction " + transactionId + " not found");
            return;
        }
        state.transactionManager.commit(transactionId).whenComplete((ignored, err) -> {
            if (err != null) {
                LOG.errorf(err, "Failed to commit transaction %s for session %s", transactionId, state.session.getId());
                sendError(state, "transaction-failed", "Transaction commit failed: " + err.getMessage());
                return;
            }
            LOG.debugf("Committed transaction %s for session %s", transactionId, state.session.getId());
            sendReceiptIfRequested(state, frame);
        });
    }

    private void handleAbort(RelaySession state, StompFrame frame) {
        if (!state.connected) {
            sendError(state, "not-connected", "CONNECT frame required before ABORT");
            return;
        }
        String transactionId = frame.header("transaction");
        if (transactionId == null || transactionId.isBlank()) {
            sendError(state, "missing-transaction-header", "ABORT requires transaction header");
            return;
        }
        if (!state.transactionManager.abort(transactionId)) {
            sendError(state, "transaction-not-found", "Transaction " + transactionId + " not found");
            return;
        }
        LOG.debugf("Aborted transaction %s for session %s", transactionId, state.session.getId());
        sendReceiptIfRequested(state, frame);
    }

    /**
     * 处理 DISCONNECT 命令
     * 断开客户端连接并清理资源
     *
     * @param state 中继会话状态对象
     * @param frame DISCONNECT 命令帧
     */
    private void handleDisconnect(RelaySession state, StompFrame frame) {
        sendReceiptIfRequested(state, frame);
        closeSession(state);
    }

    /**
     * 将 RabbitMQ 消息转发给 STOMP 客户端
     * 将 AMQP 消息转换为 STOMP MESSAGE 帧并发送
     *
     * @param state 中继会话状态对象
     * @param subscriptionId 订阅标识符
     * @param destination 目标地址字符串
     * @param message RabbitMQ 消息对象
     */
    private void forwardMessage(RelaySession state, String subscriptionId, String destination, RabbitMQMessage message) {
        if (!state.session.isOpen()) {
            return;
        }
        String body = MessageConverter.toString(message.body());
        String messageId = subscriptionId + "-" + MESSAGE_SEQUENCE.incrementAndGet();
        Map<String, String> headers = new LinkedHashMap<>();
        headers.put("subscription", subscriptionId);
        headers.put("message-id", messageId);
        headers.put("destination", destination);
        if (message.properties() instanceof JsonObject properties && properties.containsKey("contentType")) {
            headers.put("content-type", properties.getString("contentType"));
        } else {
            headers.put("content-type", "text/plain");
        }

        // 记录发送给前端的消息数据
        LOG.infof("Forwarding message to frontend - Session: %s, Subscription: %s, Destination: %s, MessageId: %s, Content: %s",
                state.session.getId(), subscriptionId, destination, messageId,
                body.length() > 200 ? body.substring(0, 200) + "..." : body);

        sendFrame(state.session, "MESSAGE", headers, body);
    }

    /**
     * 向客户端发送 STOMP 协议帧
     * 按照 STOMP 协议格式组装帧并通过 WebSocket 发送
     *
     * @param session WebSocket 会话对象
     * @param command STOMP 命令（如 CONNECTED, MESSAGE, ERROR, RECEIPT）
     * @param headers 头部信息键值对，可以为 null
     * @param body 消息体内容，可以为空字符串
     */
    private void sendFrame(Session session, String command, Map<String, String> headers, String body) {
        if (!session.isOpen()) {
            return;
        }
        StringBuilder builder = new StringBuilder();
        builder.append(command).append('\n');
        if (headers != null) {
            headers.forEach((key, value) -> builder.append(key).append(':').append(value).append('\n'));
        }
        builder.append('\n');
        if (!body.isEmpty()) {
            builder.append(body);
        }
        builder.append('\0');
        session.getAsyncRemote().sendText(builder.toString());
    }

    /**
     * 向客户端发送 ERROR 帧
     *
     * @param state 中继会话状态对象
     * @param message 错误消息简述
     * @param details 错误详细信息，可以为 null（将使用 message 作为消息体）
     */
    private void sendError(RelaySession state, String message, String details) {
        Map<String, String> headers = new LinkedHashMap<>();
        headers.put("message", message);
        String body = Objects.requireNonNullElse(details, message);
        sendFrame(state.session, "ERROR", headers, body);
    }

    /**
     * 如果客户端请求了回执，则发送 RECEIPT 帧
     * 检查帧中是否包含 receipt 头部，如果有则发送确认
     *
     * @param state 中继会话状态对象
     * @param frame 客户端发送的 STOMP 帧
     */
    private void sendReceiptIfRequested(RelaySession state, StompFrame frame) {
        String receiptId = frame.header("receipt");
        if (receiptId != null && !receiptId.isEmpty()) {
            Map<String, String> headers = Map.of("receipt-id", receiptId);
            sendFrame(state.session, "RECEIPT", headers, "");
        }
    }

    /**
     * 关闭中继会话并清理资源
     * 取消所有订阅并关闭 WebSocket 连接
     *
     * @param state 中继会话状态对象
     */
    private void closeSession(RelaySession state) {
        try {
            state.cleanup(queueMappingManager);
            if (state.session.isOpen()) {
                state.session.close();
            }
        } catch (IOException e) {
            LOG.warn("Failed to close session", e);
        }
    }

    /**
     * 恢复失效的订阅
     * 当 RabbitMQ 连接断开重连后，消费者会失效，需要重新创建
     *
     * @param state 中继会话状态对象
     * @param subscriptionId 订阅标识符
     * @param destination 目标地址对象
     */
    private void recoverSubscription(RelaySession state, String subscriptionId, Destination destination) {
        Subscription oldSubscription = state.subscriptions.get(subscriptionId);
        if (oldSubscription == null) {
            LOG.warnf("Cannot recover subscription %s: subscription not found", subscriptionId);
            return;
        }

        String queueName = oldSubscription.queueName;
        if (queueName == null || queueName.isEmpty()) {
            LOG.warnf("Cannot recover subscription %s: queue name is empty", subscriptionId);
            return;
        }

        LOG.infof("Recovering subscription %s for queue %s", subscriptionId, queueName);

        clientManager.createQueueConsumer(queueName).whenComplete((consumer, err) -> {
            if (err != null) {
                LOG.errorf(err, "Failed to recover subscription %s", subscriptionId);
                sendError(state, "subscription-recovery-failed",
                    "Failed to recover subscription " + subscriptionId + ": " + err.getMessage());
                return;
            }

            consumer.exceptionHandler(t -> {
                LOG.errorf(t, "Consumer error for recovered subscription %s, queue %s", subscriptionId, queueName);
                // 再次尝试恢复
                if (state.session.isOpen() && state.subscriptions.containsKey(subscriptionId)) {
                    LOG.infof("Re-attempting to recover subscription %s", subscriptionId);
                    recoverSubscription(state, subscriptionId, destination);
                }
            });

            consumer.handler(msg -> {
                try {
                    forwardMessage(state, subscriptionId, destination.original(), msg);
                } catch (Exception e) {
                    LOG.errorf(e, "Error forwarding message for recovered subscription %s", subscriptionId);
                }
            });

            // 取消旧的消费者
            try {
                oldSubscription.consumer.cancel();
            } catch (Exception ignored) {
                // 旧消费者可能已经失效
            }

            // 更新订阅记录
            state.subscriptions.put(subscriptionId, new Subscription(consumer, destination, queueName, oldSubscription.mapping));
            LOG.infof("Successfully recovered subscription %s", subscriptionId);
        });
    }

    /**
     * 生成临时队列名称
     * 格式为 relay.{sessionId}.{subscriptionId}，非法字符替换为连字符
     *
     * @param session WebSocket 会话对象
     * @param subscriptionId 订阅标识符
     * @return 生成的临时队列名称
     */
    private String ephemeralQueueName(Session session, String subscriptionId) {
        String base = "relay." + session.getId() + "." + subscriptionId;
        return base.replaceAll("[^a-zA-Z0-9_.-]", "-");
    }

    /**
     * 解析队列计划，决定队列的创建和配置策略
     * 根据客户端是否提供队列名称，以及头部参数来确定队列属性
     *
     * @param state 中继会话状态对象
     * @param frame SUBSCRIBE 命令帧
     * @param subscriptionId 订阅标识符
     * @return 队列计划对象，包含队列名称和配置参数
     */
    private QueuePlan resolveQueuePlan(RelaySession state, StompFrame frame,
                                       String subscriptionId) {
        String providedQueue = resolveQueueNameFromHeaders(frame);
        boolean userProvided = providedQueue != null;
        String queueName = userProvided ? providedQueue : ephemeralQueueName(state.session, subscriptionId);

        // 默认策略：
        // - 用户提供的队列：持久化，不需要声明（假设已存在），不独占，不自动删除
        // - 临时队列：非持久化，需要声明，独占，自动删除
        boolean declare = parseBooleanHeader(frame, "declare", !userProvided);
        boolean durable = parseBooleanHeader(frame, "durable", userProvided);
        boolean exclusive = parseBooleanHeader(frame, "exclusive", !userProvided);
        boolean autoDelete = parseBooleanHeader(frame, "auto-delete", !userProvided);
        autoDelete = parseBooleanHeader(frame, "auto_delete", autoDelete);

        return new QueuePlan(queueName, declare, durable, exclusive, autoDelete);
    }

    /**
     * 从 STOMP 帧头部中提取用户指定的队列名称
     * 依次尝试多个候选头部：queue, x-queue-name, x_queue_name, rabbitmq.queue
     *
     * @param frame STOMP 帧对象
     * @return 队列名称，如果未找到则返回 null
     */
    private String resolveQueueNameFromHeaders(StompFrame frame) {
        String[] candidateHeaders = {"queue", "x-queue-name", "x_queue_name", "rabbitmq.queue"};
        for (String header : candidateHeaders) {
            String value = frame.header(header);
            if (value != null) {
                String trimmed = value.trim();
                if (!trimmed.isEmpty()) {
                    return trimmed;
                }
            }
        }
        return null;
    }

    /**
     * 从 STOMP 帧头部中解析布尔值
     * 支持多种布尔值表示：1/true/yes/on 为 true，0/false/no/off 为 false
     *
     * @param frame STOMP 帧对象
     * @param headerName 头部名称
     * @param defaultValue 默认值，当头部不存在或值无效时使用
     * @return 解析后的布尔值
     */
    private boolean parseBooleanHeader(StompFrame frame, String headerName, boolean defaultValue) {
        String value = frame.header(headerName);
        if (value == null) {
            return defaultValue;
        }
        String normalized = value.trim().toLowerCase(Locale.ROOT);
        return switch (normalized) {
            case "1", "true", "yes", "on" -> true;
            case "0", "false", "no", "off" -> false;
            default -> defaultValue;
        };
    }

    /**
     * 解析自定义请求头
     * 提取客户端发送的自定义头部信息并存储在会话中
     *
     * @param state 中继会话状态对象
     * @param frame STOMP 帧
     */
    private void parseCustomHeaders(RelaySession state, StompFrame frame) {
        if (frame.headers().isEmpty()) {
            return;
        }

        // 定义标准STOMP头部，这些头部不被视为自定义头部
        Set<String> standardHeaders = Set.of(
            "accept-version", "host", "login", "passcode", "heart-beat",
            "session", "destination", "id", "ack", "receipt", "transaction",
            "content-length", "content-type"
        );

        // 遍历所有头部，提取自定义头部
        for (Map.Entry<String, String> entry : frame.headers().entrySet()) {
            String headerName = entry.getKey().toLowerCase();

            // 跳过标准STOMP头部
            if (!standardHeaders.contains(headerName)) {
                String headerValue = entry.getValue();
                state.customHeaders.put(entry.getKey(), headerValue);

                // 特殊处理auth头部，打印其值
                if ("auth".equals(headerName)) {
                    LOG.infof("Found auth header value: '%s' for session %s", headerValue, state.session.getId());
                }
                // 记录其他自定义头部（注意：不要记录敏感信息）
                else if (isSafeToLog(headerName)) {
                    LOG.debugf("Parsed custom header '%s': '%s' for session %s",
                            entry.getKey(), headerValue, state.session.getId());
                } else {
                    LOG.debugf("Parsed sensitive custom header '%s': [REDACTED] for session %s",
                            entry.getKey(), state.session.getId());
                }
            }
        }

        if (!state.customHeaders.isEmpty()) {
            LOG.infof("Found %d custom headers for session %s",
                    state.customHeaders.size(), state.session.getId());
        }
    }

    /**
     * 判断头部信息是否安全记录到日志中
     * 避免记录敏感信息如密码、令牌等
     *
     * @param headerName 头部名称
     * @return 如果安全则返回 true
     */
    private boolean isSafeToLog(String headerName) {
        String lowerHeader = headerName.toLowerCase();
        return !lowerHeader.contains("auth") &&
               !lowerHeader.contains("token") &&
               !lowerHeader.contains("password") &&
               !lowerHeader.contains("secret") &&
               !lowerHeader.contains("key");
    }

    /**
     * 中继会话类
     * 封装单个 WebSocket 连接的状态信息，包括 STOMP 帧解码器、订阅管理、连接状态和自定义请求头
     */
    private static final class RelaySession {
        private final Session session;
        private final StompFrameDecoder decoder = new StompFrameDecoder();
        private final ConcurrentMap<String, Subscription> subscriptions = new ConcurrentHashMap<>();
        private volatile boolean connected;
        private final Map<String, String> customHeaders = new ConcurrentHashMap<>();
        private final StompTransactionManager transactionManager = new StompTransactionManager();

        /**
         * 创建中继会话
         *
         * @param session WebSocket 会话对象
         */
        private RelaySession(Session session) {
            this.session = session;
        }

        /**
         * 清理会话资源
         * 取消所有订阅的消费者，清空订阅映射，并重置连接状态
         *
         * @param queueMappingManager 队列映射管理器，用于减少消费者计数
         */
        private void cleanup(QueueMappingManager queueMappingManager) {
            subscriptions.forEach((id, subscription) -> {
                try {
                    subscription.consumer.cancel();
                    // 减少消费者计数
                    if (subscription.mapping != null) {
                        queueMappingManager.decrementConsumer(subscription.mapping.cacheKey());
                    }
                } catch (Exception ignored) {
                    // best effort
                }
            });
            subscriptions.clear();
            transactionManager.clear();
            connected = false;
        }
    }

    /**
     * 订阅记录
     * 关联 RabbitMQ 消费者和目标地址，保存队列名称用于连接恢复
     *
     * @param consumer RabbitMQ 消费者对象
     * @param destination 目标地址对象
     * @param queueName RabbitMQ 队列名称，用于连接断开后重新订阅
     */
    private record Subscription(RabbitMQConsumer consumer,
                                 Destination destination,
                                 String queueName,
                                 QueueMappingManager.QueueMapping mapping) {}

    /**
     * 队列计划记录
     * 定义队列的创建和配置策略
     *
     * @param queueName 队列名称
     * @param declare 是否需要声明队列（创建队列）
     * @param durable 是否持久化，true 表示队列在 broker 重启后仍然存在
     * @param exclusive 是否独占，true 表示只有创建连接可以使用此队列
     * @param autoDelete 是否自动删除，true 表示最后一个消费者断开后自动删除队列
     */
    private record QueuePlan(String queueName, boolean declare, boolean durable, boolean exclusive, boolean autoDelete) {}


}

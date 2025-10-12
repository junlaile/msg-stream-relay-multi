# Message Stream Relay Multi - 详细技术文档

## 📋 项目概述

Message Stream Relay Multi 是一个基于 Quarkus 3.28.1 和 Java 21 构建的企业级消息流中继服务，支持多种协议间的消息转换和路由。

### 🏗️ 系统架构

```
┌─────────────────┐    WebSocket/STOMP    ┌──────────────────┐    AMQP 0.9.1    ┌─────────────────┐
│   Web Clients   │ ←────────────────────→ │  Relay Service   │ ←────────────────→ │   RabbitMQ      │
│   (STOMP)       │                      │                  │                   │   Server        │
└─────────────────┘                      └──────────────────┘                   └─────────────────┘
                      ↖ AMQP 1.0 Protocol ↗
┌─────────────────┐
│ AMQP 1.0 Clients │
└─────────────────┘
```

### 🎯 核心功能

1. **多协议支持**: STOMP over WebSocket + AMQP 1.0 原生支持
2. **消息路由**: 智能队列映射和动态队列管理
3. **协议转换**: STOMP ↔ AMQP 消息格式无缝转换
4. **高可用性**: 自动重连、订阅恢复、健康监控
5. **性能优化**: 三层缓存系统、流控制、背压处理

## 📦 项目结构

```
src/main/java/cn/junlaile/msg/stream/relay/multi/
├── 📁 common/                          # 公共组件
│   └── 📄 SystemConstants.java         # 系统常量定义
├── 📁 config/                          # 配置管理
│   ├── 📄 AmqpRelayConfig.java        # AMQP中继配置
│   ├── 📄 RabbitMQConfig.java         # RabbitMQ连接配置
│   └── 📄 StompRelayConfig.java       # STOMP中继配置
├── 📁 protocol/                        # 协议实现
│   ├── 📁 amqp/                        # AMQP 1.0协议
│   │   ├── 📄 AmqpRelayEndpoint.java   # AMQP 1.0端点
│   │   ├── 📄 LinkRole.java           # 链路角色枚举
│   │   ├── 📄 PersistentQueueSupport.java # 持久化队列支持
│   │   ├── 📄 SemanticMode.java       # 语义模式
│   │   └── 📄 SharedDetectionStrategy.java # 共享检测策略
│   ├── 📁 common/                      # 通用协议工具
│   │   ├── 📄 Destination.java        # 目标地址封装
│   │   ├── 📄 DestinationParser.java  # 地址解析器
│   │   └── 📄 MessageConverter.java   # 消息转换器
│   └── 📁 stomp/                       # STOMP协议
│       ├── 📄 AckMode.java            # 确认模式
│       ├── 📄 MessageAcknowledgmentManager.java # 消息确认管理
│       ├── 📄 MessageValidator.java   # 消息验证器
│       ├── 📄 StompError.java         # STOMP错误定义
│       ├── 📄 StompFrame.java         # STOMP帧封装
│       ├── 📄 StompFrameDecoder.java  # STOMP帧解码器
│       ├── 📄 StompRelayEndpoint.java # STOMP中继端点
│       ├── 📄 StompTransactionManager.java # 事务管理器
│       └── 📄 StompVersion.java       # STOMP版本
├── 📁 rabbit/                          # RabbitMQ集成
│   ├── 📄 QueueAttributes.java       # 队列属性
│   └── 📄 RabbitMQClientManager.java  # RabbitMQ客户端管理器
└── 📁 support/                         # 支持工具
    ├── 📄 ConnectionRateLimiter.java # 连接速率限制器
    ├── 📄 HealthCheckResource.java   # 健康检查资源
    ├── 📄 MessageFormatter.java      # 消息格式化器
    ├── 📄 QueueMappingManager.java   # 队列映射管理器
    ├── 📄 QueueMappingResource.java  # 队列映射资源
    ├── 📄 QueueOptions.java          # 队列选项
    ├── 📄 StompMetricsCollector.java # STOMP指标收集器
    └── 📄 TimeProvider.java          # 时间提供器
```

## 🔧 核心组件详解

### 1. StompRelayEndpoint - STOMP协议核心

**职责**: STOMP over WebSocket 协议的主要处理入口点

**关键特性**:
- WebSocket连接生命周期管理
- STOMP协议帧解析和路由
- 会话状态维护和订阅管理
- 心跳机制和错误处理

**依赖关系**:
```java
@Inject
public StompRelayEndpoint(
    RabbitMQClientManager clientManager,        // RabbitMQ连接管理
    QueueMappingManager queueMappingManager,    // 队列映射管理
    StompRelayConfig stompConfig,               // STOMP配置
    TimeProvider timeProvider,                  // 时间提供器
    MessageFormatter messageFormatter,          // 消息格式化
    StompMetricsCollector metrics,              // 指标收集
    ConnectionRateLimiter rateLimiter,          // 连接限流
    MessageValidator messageValidator           // 消息验证
)
```

**核心方法分析**:

#### `onOpen(Session session)` - 连接建立
```java
@OnOpen
public void onOpen(Session session) {
    // 1. 创建唯一会话ID
    String sessionId = UUID.randomUUID().toString();

    // 2. 应用连接速率限制
    ConnectionRateLimiter.Decision decision = rateLimiter.tryOpenConnection(sessionId);
    if (!decision.allowed()) {
        session.close(new CloseReason(CloseReason.CloseCodes.CANNOT_ACCEPT, decision.reason()));
        return;
    }

    // 3. 创建会话状态
    RelaySession relaySession = new RelaySession(sessionId, session, stompConfig, timeProvider);
    sessions.put(sessionId, relaySession);

    // 4. 记录连接指标
    metrics.recordConnectionOpened();
}
```

#### `handleSubscribe(RelaySession session, StompFrame frame)` - 处理订阅
```java
private CompletableFuture<Void> handleSubscribe(RelaySession session, StompFrame frame) {
    return CompletableFuture.runAsync(() -> {
        try {
            // 1. 解析目标地址
            Destination destination = destinationParser.parse(frame.header("destination"));

            // 2. 获取或创建队列映射
            QueueMappingManager.QueueMapping mapping = queueMappingManager.resolveQueue(
                destination.original(), destination.exchange(), destination.routingKey());

            // 3. 如果是新队列，声明并绑定
            if (mapping.isNew()) {
                declareAndBindQueue(mapping, destination);
            }

            // 4. 创建消费者
            createConsumer(session, frame.header("id"), mapping.queueName());

        } catch (Exception e) {
            handleError(session, frame, e);
        }
    });
}
```

#### `handleSend(RelaySession session, StompFrame frame)` - 处理消息发送
```java
private CompletableFuture<Void> handleSend(RelaySession session, StompFrame frame) {
    // 1. 验证消息格式
    MessageValidator.ValidationResult result = messageValidator.validate(frame);
    if (!result.valid()) {
        sendError(session, result.error(), result.message());
        return CompletableFuture.completedFuture(null);
    }

    // 2. 解析目标地址
    Destination destination = destinationParser.parse(frame.header("destination"));

    // 3. 转换消息格式
    Map<String, Object> properties = messageConverter.extractMessageProperties(frame);
    Buffer body = messageConverter.toVertxBuffer(frame.body());

    // 4. 发布到RabbitMQ
    return clientManager.publish(destination.exchange(), destination.routingKey(), body, properties);
}
```

### 2. AmqpRelayEndpoint - AMQP 1.0协议实现

**职责**: 处理AMQP 1.0协议连接和消息路由

**关键特性**:
- AMQP 1.0容器管理
- 链路生命周期管理
- 流控制和背压处理
- 共享队列智能检测

**核心流程**:

#### 连接处理流程
```java
private void handleConnection(ProtonConnection connection) {
    // 1. 设置容器ID
    String containerId = "relay-" + UUID.randomUUID().toString();
    connection.setContainer(containerId);

    // 2. 创建连接上下文
    ConnectionContext context = new ConnectionContext(connection, containerId);
    connections.put(connection, context);

    // 3. 设置连接处理器
    connection.closeHandler(this::onConnectionClose);
    connection.sessionOpenHandler(this::onSessionOpen);

    // 4. 记录连接指标
    metrics.recordConnectionAttempt();
}
```

#### 流控制机制
```java
private static final class FlowController {
    private final Deque<RabbitMQMessage> buffer = new ArrayDeque<>();
    private final AtomicBoolean consumerPaused = new AtomicBoolean(false);
    private final FlowSettings flowSettings;

    public void handleDelivery(RabbitMQMessage message) {
        // 背压处理策略
        if (buffer.size() >= flowSettings.bufferSize) {
            switch (flowSettings.overflowPolicy) {
                case DROP_OLDEST:
                    buffer.pollFirst(); // 丢弃最旧消息
                    break;
                case DROP_NEW:
                    return; // 丢弃新消息
                case BLOCK:
                    pauseConsumer(); // 暂停消费者
                    break;
            }
        }
        buffer.offerLast(message);
        drainBuffer(); // 尝试处理缓冲区消息
    }
}
```

### 3. RabbitMQClientManager - 连接管理核心

**职责**: RabbitMQ连接的生命周期管理和健康监控

**关键特性**:
- 自动连接恢复
- 连接健康监控
- 队列操作封装
- 指标收集和监控

**初始化流程**:
```java
@PostConstruct
void start() {
    client.start()
        .onSuccess(ignored -> {
            connectionHealthy.set(true);
            lastSuccessfulOperation.set(timeProvider.highPrecisionTimeMillis());
            reconnectAttempts.set(0);
            LOG.infof("Connected to RabbitMQ at %s:%d", config.host(), config.port());
        })
        .onFailure(err -> {
            connectionHealthy.set(false);
            reconnectAttempts.incrementAndGet();
            LOG.errorf(err, "Unable to connect to RabbitMQ at %s:%d", config.host(), config.port());
        });
}
```

**自动重连机制**:
```java
public CompletionStage<Void> ensureConnected() {
    if (client.isConnected()) {
        return CompletableFuture.completedFuture(null);
    }

    connectionHealthy.set(false);
    LOG.warnf("RabbitMQ connection lost, attempting to reconnect (attempt %d)", reconnectAttempts.incrementAndGet());

    return client.start()
        .toCompletionStage()
        .whenComplete((ignored, err) -> {
            if (err == null) {
                connectionHealthy.set(true);
                lastSuccessfulOperation.set(timeProvider.highPrecisionTimeMillis());
                reconnectAttempts.set(0);
            } else {
                connectionHealthy.set(false);
            }
        });
}
```

### 4. QueueMappingManager - 队列映射管理系统

**职责**: 三层映射缓存系统，管理前端队列名到RabbitMQ队列的映射

**架构设计**:
```java
public class QueueMappingManager {
    // 第一层映射: 前端队列名称 → 规则
    private final ConcurrentMap<String, String> destinationToRule = new ConcurrentHashMap<>();

    // 第二层映射: 规则 → 唯一ID
    private final ConcurrentMap<String, String> ruleToId = new ConcurrentHashMap<>();

    // 第三层映射: 唯一ID → 队列信息
    private final ConcurrentMap<String, QueueInfo> idToQueueInfo = new ConcurrentHashMap<>();
}
```

**队列映射算法**:

#### 规则生成
```java
private String buildRule(String destination, String exchange, String routingKey, String optionsTag) {
    return String.format("%s->%s:%s|%s", destination, exchange, routingKey, optionsTag);
}
```

#### 队列ID生成
```java
private String generateQueueId(String rule) {
    // 使用MurmurHash3算法生成稳定的ID
    return "relay-" + Math.abs(Hashing.murmur3_32_fixed().hashString(rule, StandardCharsets.UTF_8).asInt());
}
```

#### 映射解析流程
```java
public QueueMapping resolveQueue(String destination, String exchange, String routingKey, QueueOptions options) {
    // 1. 生成规则和选项标签
    String rule = buildRule(destination, exchange, routingKey, options.tag());

    // 2. 检查第一层缓存
    String existingRule = destinationToRule.get(destination);
    if (existingRule != null && existingRule.equals(rule)) {
        // 规则匹配，查找现有队列
        String queueId = ruleToId.get(rule);
        if (queueId != null) {
            QueueInfo queueInfo = idToQueueInfo.get(queueId);
            if (queueInfo != null && !queueInfo.isExpired()) {
                return new QueueMapping(queueInfo.queueName(), false, options);
            }
        }
    }

    // 3. 创建新队列映射
    return createNewQueueMapping(destination, rule, options);
}
```

### 5. MessageConverter - 协议转换核心

**职责**: 不同协议间的消息格式转换和属性映射

**STOMP → AMQP 转换**:
```java
public static Map<String, Object> extractMessageProperties(StompFrame frame) {
    Map<String, Object> properties = new LinkedHashMap<>();

    // 基本属性映射
    copyIfPresent(frame, properties, "content-type", "contentType");
    parseInteger(frame, properties, "priority");
    parsePersistent(frame, properties); // 持久化标志转换
    parseLong(frame, properties, "expiration");

    // 消息ID相关
    copyIfPresent(frame, properties, "message-id", "messageId");
    copyIfPresent(frame, properties, "reply-to", "replyTo");
    copyIfPresent(frame, properties, "correlation-id", "correlationId");

    // 时间戳
    parseLong(frame, properties, "timestamp");

    // 自定义头部（x-前缀）
    frame.headers().forEach((key, value) -> {
        if (key != null && key.startsWith("x-") && isNotBlank(value)) {
            properties.put(key, value);
        }
    });

    return properties;
}
```

**AMQP → STOMP 转换**:
```java
public static Map<String, String> convertToStompHeaders(RabbitMQMessage message) {
    Map<String, String> headers = new LinkedHashMap<>();

    com.rabbitmq.client.BasicProperties basicProps = message.properties();
    JsonObject props = new JsonObject();

    // 转换BasicProperties到JsonObject
    if (basicProps.getContentType() != null) {
        props.put("contentType", basicProps.getContentType());
    }
    // ... 其他属性转换

    // 映射到STOMP头部
    copyIfPresent(props, headers, "contentType", "content-type");
    copyIfPresent(props, headers, "messageId", "message-id");
    putNumber(props, headers, "priority");
    putBoolean(props, headers, "deliveryMode", "persistent");

    return headers;
}
```

## 🔄 系统初始化流程

### Quarkus容器启动顺序

```mermaid
graph TD
    A[Quarkus容器启动] --> B[配置类加载]
    B --> C[RabbitMQClientManager初始化]
    C --> D[AmqpRelayEndpoint启动]
    D --> E[StompRelayEndpoint注册]
    E --> F[调度器启动]
    F --> G[系统就绪]

    C --> C1[建立RabbitMQ连接]
    C1 --> C2[设置健康监控]

    D --> D1[检查enabled配置]
    D1 --> D2[创建ProtonServer]
    D2 --> D3[启动监听端口]

    E --> E1[WebSocket端点注册]
    E1 --> E2[STOMP处理器准备]

    F --> F1[队列清理任务]
    F --> F2[心跳检查任务]
```

### 详细初始化过程

#### 1. 配置类加载 (CDI初始化)
```java
// 配置类通过CDI自动注入
@ApplicationScoped
public class RabbitMQClientManager {
    @Inject
    public RabbitMQClientManager(Vertx vertx, RabbitMQConfig config, TimeProvider timeProvider) {
        // 配置参数验证和初始化
    }
}
```

#### 2. RabbitMQ连接建立
```java
@PostConstruct
void start() {
    RabbitMQOptions options = new RabbitMQOptions()
        .setHost(config.host())
        .setPort(config.port())
        .setUser(config.username())
        .setPassword(config.password())
        .setAutomaticRecoveryEnabled(config.automaticRecovery())
        .setRequestedHeartbeat(config.requestedHeartbeatSeconds())
        .setNetworkRecoveryInterval(config.networkRecoveryIntervalSeconds() * 1000L)
        .setSsl(config.ssl());

    this.client = RabbitMQClient.create(vertx, options);
    this.client.start();
}
```

#### 3. AMQP端点启动
```java
@Startup  // 确保在应用启动时创建
@ApplicationScoped
public class AmqpRelayEndpoint {

    @PostConstruct
    void start() {
        if (!config.endpoint().enabled()) {
            LOG.info("🔌 AMQP relay endpoint disabled");
            return;
        }

        // 创建Proton服务器
        server = ProtonServer.create(vertx)
            .connectHandler(this::handleConnection)
            .listen(config.endpoint().port(), config.endpoint().host(), result -> {
                if (result.succeeded()) {
                    LOG.infof("✅ AmqpRelayEndpoint listening on %s:%d",
                        config.endpoint().host(), config.endpoint().port());
                } else {
                    LOG.error("❌ Failed to start AMQP endpoint", result.cause());
                }
            });
    }
}
```

## 📨 STOMP消息解析流程

### STOMP协议帧结构

```
COMMAND
header1:value1
header2:value2

Body^@
```

### 完整处理流程

```mermaid
sequenceDiagram
    participant C as Client
    participant E as StompRelayEndpoint
    participant D as StompFrameDecoder
    participant V as MessageValidator
    participant P as DestinationParser
    participant Q as QueueMappingManager
    participant R as RabbitMQ

    C->>E: WebSocket Message
    E->>D: 解析STOMP帧
    D->>E: StompFrame
    E->>V: 验证消息格式
    V-->>E: ValidationResult

    alt 验证成功
        E->>P: 解析目标地址
        P-->>E: Destination
        E->>Q: 解析队列映射
        Q-->>E: QueueMapping

        alt SEND命令
            E->>R: 发布消息
            R-->>E: 发布结果
        else SUBSCRIBE命令
            E->>R: 创建消费者
            R-->>E: 消费者创建结果
        end
    else 验证失败
        E->>C: ERROR帧
    end
```

### 帧解析实现

#### StompFrameDecoder - 字节流解析
```java
public StompFrame decode(Buffer buffer) {
    // 1. 查找命令行结束位置
    int commandEnd = buffer.indexOf((byte) '\n');
    if (commandEnd == -1) {
        return null; // 帧不完整
    }

    // 2. 解析命令
    String command = buffer.getString(0, commandEnd).trim();

    // 3. 解析头部
    int headersStart = commandEnd + 1;
    int headersEnd = findHeadersEnd(buffer, headersStart);
    Map<String, String> headers = parseHeaders(buffer, headersStart, headersEnd);

    // 4. 解析消息体
    int bodyStart = headersEnd + 1;
    String body = extractBody(buffer, bodyStart);

    return new StompFrame(command, headers, body);
}
```

#### 消息验证
```java
public ValidationResult validate(StompFrame frame) {
    // 1. 基本格式验证
    if (frame == null || frame.command() == null || frame.command().isBlank()) {
        return ValidationResult.createInvalid(StompError.INVALID_MESSAGE, "Missing STOMP command");
    }

    // 2. 头部数量限制
    if (frame.headers().size() > MAX_HEADER_COUNT) {
        return ValidationResult.createInvalid(StompError.INVALID_MESSAGE, "Too many headers");
    }

    // 3. 头部名称验证
    for (Map.Entry<String, String> entry : frame.headers().entrySet()) {
        if (!isValidHeaderName(entry.getKey())) {
            return ValidationResult.createInvalid(StompError.INVALID_MESSAGE,
                "Invalid header name: " + entry.getKey());
        }
        if (entry.getValue() != null && entry.getValue().length() > MAX_HEADER_VALUE_LENGTH) {
            return ValidationResult.createInvalid(StompError.INVALID_MESSAGE,
                "Header value too long: " + entry.getKey());
        }
    }

    // 4. 消息体大小限制
    String body = frame.body();
    if (body != null && body.getBytes(StandardCharsets.UTF_8).length > MAX_BODY_BYTES) {
        return ValidationResult.createInvalid(StompError.INVALID_MESSAGE,
            "Message body exceeds allowed size");
    }

    // 5. 命令特定验证
    String command = frame.command().toUpperCase();
    return validateCommandSpecific(frame, command);
}
```

### 目标地址解析

#### DestinationParser - 地址解析
```java
public Destination parse(String destination) {
    if (destination == null || destination.isBlank()) {
        throw new IllegalArgumentException("Destination cannot be null or empty");
    }

    if (destination.startsWith("/queue/")) {
        // 队列格式: /queue/queue-name
        return parseQueueDestination(destination);
    } else if (destination.startsWith("/exchange/")) {
        // 交换机格式: /exchange/exchange-name/routing-key
        return parseExchangeDestination(destination);
    } else {
        throw new IllegalArgumentException("Unsupported destination format: " + destination);
    }
}

private Destination parseQueueDestination(String destination) {
    String queueName = destination.substring("/queue/".length());
    return new Destination(
        destination,
        "",        // 默认交换机
        queueName, // 队列名作为路由键
        Destination.Type.QUEUE
    );
}

private Destination parseExchangeDestination(String destination) {
    String path = destination.substring("/exchange/".length());
    String[] parts = path.split("/", 2);

    if (parts.length < 1) {
        throw new IllegalArgumentException("Invalid exchange destination: " + destination);
    }

    String exchangeName = parts[0];
    String routingKey = parts.length > 1 ? parts[1] : "";

    return new Destination(
        destination,
        exchangeName,
        routingKey,
        Destination.Type.EXCHANGE
    );
}
```

## 🐰 RabbitMQ数据处理流程

### 队列管理策略

#### 队列类型支持
```java
public enum QueueType {
    DYNAMIC,  // 动态队列 - 每个客户端独立队列
    SHARED    // 共享队列 - 多客户端负载均衡
}
```

#### 队列选项配置
```java
public record QueueOptions(
    String queuePrefix,        // 队列前缀 ("dyn-" 或 "shared.")
    boolean durable,           // 是否持久化
    boolean exclusive,         // 是否独占
    boolean autoDelete,        // 是否自动删除
    long idleTimeoutMs,        // 空闲超时时间
    QueueType type            // 队列类型
) {
    public static QueueOptions dynamic(AmqpRelayConfig config) {
        long idleMs = Math.max(0, config.dynamicQueueIdleTtlSeconds()) * SystemConstants.MILLISECONDS_PER_SECOND;
        return new QueueOptions(
            config.dynamicQueuePrefix(),
            config.dynamicQueueDurable(),
            config.dynamicQueueExclusive(),
            config.dynamicQueueAutoDelete(),
            idleMs,
            QueueType.DYNAMIC
        );
    }

    public static QueueOptions shared(AmqpRelayConfig config) {
        long idleMs = Math.max(0, config.sharedIdleTtlSeconds()) * SystemConstants.MILLISECONDS_PER_SECOND;
        return new QueueOptions(
            config.sharedQueuePrefix(),
            config.sharedQueueDurable(),
            false, // 共享队列不能独占
            config.autoDeleteShared(),
            idleMs,
            QueueType.SHARED
        );
    }
}
```

### 消息消费流程

#### 消费者创建
```java
public CompletionStage<RabbitMQConsumer> createQueueConsumer(String queueName, boolean autoAck) {
    Promise<RabbitMQConsumer> promise = Promise.promise();

    io.vertx.rabbitmq.QueueOptions options = new io.vertx.rabbitmq.QueueOptions();
    options.setAutoAck(autoAck);

    client.basicConsumer(queueName, options, promise);

    return promise.future()
        .toCompletionStage()
        .whenComplete((consumer, err) -> {
            if (err == null) {
                lastSuccessfulOperation.set(timeProvider.highPrecisionTimeMillis());
                LOG.debugf("Created consumer for queue: %s (autoAck=%s)", queueName, autoAck);

                // 设置消息处理器
                consumer.handler(this::handleMessage);
            } else {
                LOG.errorf(err, "Failed to create consumer for queue: %s", queueName);
            }
        });
}
```

#### 消息处理
```java
private void handleMessage(RabbitMQMessage message) {
    try {
        // 1. 获取消息元数据
        String queueName = message.envelope().getRoutingKey();
        long deliveryTag = message.envelope().getDeliveryTag();

        // 2. 转换消息格式
        Map<String, String> stompHeaders = messageConverter.convertToStompHeaders(message);
        Buffer body = message.body();

        // 3. 构造STOMP MESSAGE帧
        StompFrame responseFrame = new StompFrame("MESSAGE", stompHeaders, body.toString());

        // 4. 查找对应的订阅会话
        RelaySession session = findSessionByQueue(queueName);
        if (session != null) {
            // 5. 发送给客户端
            sendMessage(session, responseFrame);

            // 6. 如果是手动确认模式，确认消息
            if (!autoAck) {
                acknowledge(deliveryTag, false);
            }
        } else {
            LOG.warnf("No session found for queue: %s", queueName);
        }

    } catch (Exception e) {
        LOG.errorf(e, "Error processing message from queue: %s", message.envelope().getRoutingKey());
    }
}
```

### 消息发布流程

#### 发布实现
```java
public CompletionStage<Void> publish(String exchange, String routingKey, Buffer body, Map<String, Object> properties) {
    Promise<Void> promise = Promise.promise();

    try {
        // 构建BasicProperties（这里简化了实际实现）
        com.rabbitmq.client.BasicProperties props = buildBasicProperties(properties);

        // 发布消息
        client.basicPublish(exchange, routingKey, body, props, ar -> {
            if (ar.succeeded()) {
                lastSuccessfulOperation.set(timeProvider.highPrecisionTimeMillis());
                promise.complete();
            } else {
                promise.fail(ar.cause());
            }
        });

    } catch (Exception e) {
        promise.fail(e);
    }

    return promise.future().toCompletionStage();
}
```

#### 消息确认机制
```java
public CompletionStage<Void> acknowledge(long deliveryTag, boolean multiple) {
    Promise<Void> promise = Promise.promise();

    client.basicAck(deliveryTag, multiple, ar -> {
        if (ar.succeeded()) {
            lastSuccessfulOperation.set(timeProvider.highPrecisionTimeMillis());
            promise.complete();
        } else {
            promise.fail(ar.cause());
        }
    });

    return promise.future().toCompletionStage();
}

public CompletionStage<Void> negativeAcknowledge(long deliveryTag, boolean multiple, boolean requeue) {
    Promise<Void> promise = Promise.promise();

    client.basicNack(deliveryTag, multiple, requeue, ar -> {
        if (ar.succeeded()) {
            lastSuccessfulOperation.set(timeProvider.highPrecisionTimeMillis());
            promise.complete();
        } else {
            promise.fail(ar.cause());
        }
    });

    return promise.future().toCompletionStage();
}
```

## 🔍 技术难点详尽描述

### 1. 三层缓存映射系统设计

#### 难点背景
在消息中继系统中，需要将前端客户端使用的友好队列名映射到RabbitMQ中的实际队列名。这个映射需要考虑：
- 多个客户端可能使用相同的逻辑队列名
- 需要区分广播模式和共享模式
- 需要避免队列名冲突
- 需要支持队列的自动清理

#### 解决方案设计
```java
public class QueueMappingManager {
    // 三层缓存架构
    private final ConcurrentMap<String, String> destinationToRule = new ConcurrentHashMap<>();
    private final ConcurrentMap<String, String> ruleToId = new ConcurrentHashMap<>();
    private final ConcurrentMap<String, QueueInfo> idToQueueInfo = new ConcurrentHashMap<>();

    private static final class QueueInfo {
        private final String queueName;
        private final long creationTime;
        private final long lastAccessTime;
        private final long idleTimeoutMs;
        private final QueueOptions options;

        public boolean isExpired() {
            return (timeProvider.currentTimeMillis() - lastAccessTime) > idleTimeoutMs;
        }
    }
}
```

#### 核心算法实现

**规则生成算法**:
```java
private String buildRule(String destination, String exchange, String routingKey, String optionsTag) {
    // 格式: destination->exchange:routingKey|optionsTag
    // 示例: /queue/test->:test|DYNAMIC
    return String.format("%s->%s:%s|%s", destination, exchange, routingKey, optionsTag);
}
```

**稳定哈希算法**:
```java
private String generateQueueId(String rule) {
    // 使用MurmurHash3确保相同规则生成相同ID
    int hash = Hashing.murmur3_32_fixed()
        .hashString(rule, StandardCharsets.UTF_8)
        .asInt();
    return "relay-" + Math.abs(hash);
}
```

**映射解析算法**:
```java
public QueueMapping resolveQueue(String destination, String exchange, String routingKey, QueueOptions options) {
    String rule = buildRule(destination, exchange, routingKey, options.tag());

    // 检查是否已有相同映射
    String existingRule = destinationToRule.get(destination);
    if (existingRule != null && existingRule.equals(rule)) {
        String queueId = ruleToId.get(rule);
        if (queueId != null) {
            QueueInfo queueInfo = idToQueueInfo.get(queueId);
            if (queueInfo != null && !queueInfo.isExpired()) {
                // 复用现有队列
                queueInfo.updateLastAccessTime();
                return new QueueMapping(queueInfo.queueName(), false, options);
            }
        }
    }

    // 创建新映射
    return createNewQueueMapping(destination, rule, options);
}
```

#### 优势分析
1. **性能优化**: 三层缓存减少重复计算
2. **内存效率**: 及时清理过期映射
3. **并发安全**: 使用ConcurrentHashMap保证线程安全
4. **稳定性**: 哈希算法确保映射一致性

### 2. STOMP协议解析和状态管理

#### 难点背景
STOMP协议是基于文本的简单协议，但在WebSocket环境下需要处理：
- 消息分帧和缓冲
- 会话状态维护
- 事务支持
- 心跳机制

#### 会话状态管理
```java
public static final class RelaySession {
    private final String sessionId;
    private final Session webSocketSession;
    private final StompRelayConfig config;
    private final TimeProvider timeProvider;

    // 订阅管理
    private final Map<String, Subscription> subscriptions = new ConcurrentHashMap<>();

    // 事务管理
    private final StompTransactionManager transactions;

    // 心跳状态
    private volatile HeartbeatState heartbeatState;

    // 连接状态
    private volatile boolean connected = false;
}
```

#### 分帧处理实现
```java
public class StompFrameDecoder {
    private Buffer buffer = Buffer.buffer();

    public StompFrame decode(Buffer incoming) {
        // 1. 追加新数据
        buffer.appendBuffer(incoming);

        // 2. 查找帧结束符 (NULL字符)
        int frameEnd = buffer.indexOf((byte) 0);
        if (frameEnd == -1) {
            return null; // 帧不完整
        }

        // 3. 提取完整帧
        Buffer frameBuffer = buffer.getBuffer(0, frameEnd + 1);
        buffer = buffer.getBuffer(frameEnd + 1, buffer.length());

        // 4. 解析帧
        return parseFrame(frameBuffer);
    }

    private StompFrame parseFrame(Buffer frameBuffer) {
        // 解析命令、头部、消息体
        // 处理转义字符和编码
    }
}
```

#### 事务管理实现
```java
public class StompTransactionManager {
    private final Map<String, Transaction> transactions = new ConcurrentHashMap<>();

    public boolean enlist(String transactionId, TransactionOperation operation) {
        Transaction transaction = transactions.computeIfAbsent(transactionId, id -> new Transaction());
        return transaction.addOperation(operation);
    }

    public CompletableFuture<Void> commit(String transactionId) {
        Transaction transaction = transactions.remove(transactionId);
        if (transaction == null) {
            return CompletableFuture.failedFuture(new IllegalArgumentException("Transaction not found: " + transactionId));
        }

        return transaction.commit();
    }

    private static final class Transaction {
        private final List<TransactionOperation> operations = new ArrayList<>();

        public boolean addOperation(TransactionOperation operation) {
            return operations.add(operation);
        }

        public CompletableFuture<Void> commit() {
            // 并行执行所有操作
            List<CompletableFuture<Void>> futures = operations.stream()
                .map(TransactionOperation::execute)
                .collect(Collectors.toList());

            return CompletableFuture.allOf(futures.toArray(new CompletableFuture[0]));
        }
    }
}
```

### 3. 流控制和背压处理

#### 难点背景
在高吞吐量场景下，需要防止消费者被消息淹没，实现：
- 基于信用的流控制
- 缓冲区管理
- 溢出策略
- 动态调节

#### 流控制实现
```java
public class FlowController {
    private final Deque<RabbitMQMessage> buffer = new ArrayDeque<>();
    private final AtomicBoolean consumerPaused = new AtomicBoolean(false);
    private final AtomicInteger credits = new AtomicInteger(0);
    private final FlowSettings settings;

    public void handleDelivery(RabbitMQMessage message) {
        // 1. 检查缓冲区状态
        if (buffer.size() >= settings.bufferSize) {
            handleOverflow(message);
            return;
        }

        // 2. 添加到缓冲区
        buffer.offerLast(message);

        // 3. 尝试处理消息
        drainBuffer();
    }

    private void handleOverflow(RabbitMQMessage incoming) {
        switch (settings.overflowPolicy) {
            case DROP_OLDEST:
                buffer.pollFirst(); // 丢弃最旧消息
                buffer.offerLast(incoming);
                break;

            case DROP_NEW:
                // 直接丢弃新消息
                LOG.warn("Dropping incoming message due to buffer overflow");
                break;

            case BLOCK:
                pauseConsumer();
                // 等待缓冲区有空间
                break;
        }
    }

    private void drainBuffer() {
        while (!buffer.isEmpty() && hasCredits()) {
            RabbitMQMessage message = buffer.pollFirst();
            if (message != null) {
                processMessage(message);
                decrementCredits();
            }
        }

        // 检查是否需要恢复消费者
        if (consumerPaused.get() && buffer.size() < settings.resumeThreshold) {
            resumeConsumer();
        }
    }
}
```

### 4. 多协议消息转换

#### 难点背景
不同协议的消息格式和语义存在差异：
- 头部名称和格式不同
- 数据类型转换
- 消息属性映射
- 编码处理

#### 转换策略
```java
public class MessageConverter {
    // STOMP到AMQP转换
    public static Map<String, Object> extractMessageProperties(StompFrame frame) {
        Map<String, Object> properties = new LinkedHashMap<>();

        // 标准头部映射
        copyIfPresent(frame, properties, "content-type", "contentType");
        copyIfPresent(frame, properties, "message-id", "messageId");
        copyIfPresent(frame, properties, "reply-to", "replyTo");
        copyIfPresent(frame, properties, "correlation-id", "correlationId");

        // 数值类型处理
        parseInteger(frame, properties, "priority");
        parseLong(frame, properties, "expiration");
        parseLong(frame, properties, "timestamp");

        // 布尔类型处理
        parsePersistent(frame, properties); // special handling for persistent flag

        // 自定义头部
        frame.headers().forEach((key, value) -> {
            if (key != null && key.startsWith("x-") && isNotBlank(value)) {
                properties.put(key, value);
            }
        });

        return properties;
    }

    // AMQP到STOMP转换
    public static Map<String, String> convertToStompHeaders(RabbitMQMessage message) {
        Map<String, String> headers = new LinkedHashMap<>();

        com.rabbitmq.client.BasicProperties props = message.properties();
        if (props == null) {
            return headers;
        }

        // 转换基本属性
        copyIfPresent(props, headers, "contentType", "content-type");
        copyIfPresent(props, headers, "messageId", "message-id");
        copyIfPresent(props, headers, "replyTo", "reply-to");
        copyIfPresent(props, headers, "correlationId", "correlation-id");

        // 数值类型转换
        putNumber(props, headers, "priority");
        putNumber(props, headers, "expiration");
        putNumber(props, headers, "timestamp");

        // 布尔类型转换
        putBoolean(props, headers, "deliveryMode", "persistent");

        // 自定义头部
        Map<String, Object> customHeaders = props.getHeaders();
        if (customHeaders != null) {
            customHeaders.forEach((key, value) -> {
                if (key != null && key.startsWith("x-") && value != null) {
                    headers.put(key, Objects.toString(value));
                }
            });
        }

        return headers;
    }
}
```

### 5. 高并发和线程安全

#### 难点背景
在高并发环境下需要保证：
- 共享状态的线程安全
- 性能优化
- 死锁避免
- 资源竞争管理

#### 并发安全策略
```java
public class ConnectionRateLimiter {
    // 使用原子类保证操作的原子性
    private final AtomicInteger activeConnections = new AtomicInteger();
    private final AtomicInteger globalWindowCount = new AtomicInteger();

    // 使用ConcurrentHashMap保证线程安全
    private final Map<String, SessionWindow> sessionWindows = new ConcurrentHashMap<>();

    public Decision tryOpenConnection(String sessionId) {
        // 1. 原子检查和增加连接数
        if (activeConnections.get() >= maxConnections) {
            return Decision.createRejected("Maximum connection limit reached");
        }

        // 2. 创建会话窗口
        SessionWindow window = new SessionWindow(timeProvider.currentTimeMillis());
        sessionWindows.put(sessionId, window);

        // 3. 原子增加连接计数
        activeConnections.incrementAndGet();

        return Decision.createAllowed();
    }

    // 使用synchronized保证方法级别的同步
    private synchronized void refreshGlobalWindow(long now) {
        if (now - globalWindowStart >= WINDOW_MS) {
            globalWindowStart = now;
            globalWindowCount.set(0);
        }
    }
}
```

## 🌐 AMQP 1.0 协议实现详解

### AMQP 1.0 vs AMQP 0.9.1

| 特性 | AMQP 0.9.1 (RabbitMQ) | AMQP 1.0 |
|------|---------------------|----------|
| 协议类型 | 二进制协议 | 标准化协议 |
| 连接模型 | Connection → Channel | Connection → Session → Link |
| 寻址 | 队列/交换机路由 | Node + Address |
| 流控制 | 基础的basic.qos | 基于信用的流控 |
| 消息格式 | 自定义格式 | 标准化消息格式 |
| 传输层 | TCP | 可运行于多种传输层 |

### AMQP 1.0 连接模型

```
┌─────────────────┐
│   Container     │  (应用程序容器)
└─────────┬───────┘
          │
┌─────────▼───────┐
│   Connection    │  (网络连接)
└─────────┬───────┘
          │
┌─────────▼───────┐
│    Session      │  (会话上下文)
└─────────┬───────┘
          │
┌─────────▼───────┐
│     Link        │  (通信链路)
│  ┌───────────┐  │
│  │  Sender   │  │ (发送方)
│  │  Receiver │  │ (接收方)
│  └───────────┘  │
└─────────────────┘
```

### AmqpRelayEndpoint 实现架构

#### 连接处理
```java
private void handleConnection(ProtonConnection connection) {
    // 1. 设置容器ID
    String containerId = "relay-" + UUID.randomUUID().toString();
    connection.setContainer(containerId);

    // 2. 创建连接上下文
    ConnectionContext context = new ConnectionContext(connection, containerId);
    connections.put(connection, context);

    // 3. 设置连接事件处理器
    connection.closeHandler(this::onConnectionClose);
    connection.sessionOpenHandler(this::onSessionOpen);

    // 4. 发送打开帧
    connection.open();
}

private void onSessionOpen(ProtonSession session) {
    // 1. 创建会话上下文
    SessionContext sessionContext = new SessionContext(session);
    session.getConnection().attachments().set("session-context", sessionContext);

    // 2. 设置链路事件处理器
    session.receiverOpenHandler(this::onReceiverOpen);
    session.senderOpenHandler(this::onSenderOpen);

    // 3. 打开会话
    session.open();
}
```

#### 链路管理

**接收器链路 (Receiver) - 客户端发送消息**:
```java
private void onReceiverOpen(ProtonReceiver receiver) {
    try {
        // 1. 解析源地址
        Source source = receiver.getSource();
        String address = source.getAddress();

        // 2. 解析目标地址
        Destination destination = destinationParser.parse("/exchange/" + address);

        // 3. 获取队列映射
        QueueMappingManager.QueueMapping mapping = queueMappingManager.resolveQueue(
            destination.original(), destination.exchange(), destination.routingKey());

        // 4. 检测是否为共享队列
        boolean isShared = detectSharedQueue(source, mapping.options());

        // 5. 创建流控制器
        FlowController flowController = new FlowController(flowSettings);

        // 6. 创建链路上下文
        LinkContext linkContext = new LinkContext(receiver, destination, mapping, isShared, flowController);
        receiver.attachments().set("link-context", linkContext);

        // 7. 设置消息处理器
        receiver.handler((delivery, message) -> {
            handleMessageDelivery(linkContext, delivery, message);
        });

        // 8. 打开链路
        receiver.setTarget(new Target());
        receiver.open();

        LOG.infof("Opened receiver for address: %s (shared: %s)", address, isShared);

    } catch (Exception e) {
        LOG.errorf(e, "Failed to open receiver for address: %s", receiver.getSource().getAddress());
        receiver.close();
    }
}
```

**发送器链路 (Sender) - 客户端接收消息**:
```java
private void onSenderOpen(ProtonSender sender) {
    try {
        // 1. 解析目标地址
        Target target = sender.getTarget();
        String address = target.getAddress();

        // 2. 解析目标地址
        Destination destination = destinationParser.parse("/queue/" + address);

        // 3. 获取队列映射
        QueueMappingManager.QueueMapping mapping = queueMappingManager.resolveQueue(
            destination.original(), destination.exchange(), destination.routingKey());

        // 4. 如果是新队列，声明并绑定
        if (mapping.isNew()) {
            declareAndBindQueue(mapping, destination);
        }

        // 5. 创建消费者
        createAmqpConsumer(sender, mapping.queueName());

        // 6. 打开链路
        sender.setSource(new Source());
        sender.open();

        LOG.infof("Opened sender for address: %s -> queue: %s", address, mapping.queueName());

    } catch (Exception e) {
        LOG.errorf(e, "Failed to open sender for address: %s", sender.getTarget().getAddress());
        sender.close();
    }
}
```

#### 消息处理流程

**接收消息处理**:
```java
private void handleMessageDelivery(LinkContext linkContext, ProtonDelivery delivery, Message message) {
    try {
        // 1. 转换AMQP消息为RabbitMQ消息
        Buffer body = convertAmqpMessageToBuffer(message);
        Map<String, Object> properties = extractAmqpMessageProperties(message);

        // 2. 发布到RabbitMQ
        clientManager.publish(
            linkContext.destination().exchange(),
            linkContext.destination().routingKey(),
            body,
            properties
        ).whenComplete((result, err) -> {
            if (err == null) {
                // 3. 确认消息
                delivery.disposition(Accepted.getInstance());
                delivery.settle();
            } else {
                // 4. 拒绝消息
                delivery.disposition(new Rejected());
                delivery.settle();
                LOG.errorf(err, "Failed to publish message to RabbitMQ");
            }
        });

    } catch (Exception e) {
        LOG.errorf(e, "Error processing message delivery");
        delivery.disposition(new Rejected());
        delivery.settle();
    }
}
```

**发送消息处理**:
```java
private void createAmqpConsumer(ProtonSender sender, String queueName) {
    clientManager.createQueueConsumer(queueName, false) // 手动确认模式
        .whenComplete((consumer, err) -> {
            if (err == null) {
                // 设置消息处理器
                consumer.handler(rabbitMessage -> {
                    handleRabbitToAmqpMessage(sender, rabbitMessage);
                });

                LOG.infof("Created AMQP consumer for queue: %s", queueName);
            } else {
                LOG.errorf(err, "Failed to create consumer for queue: %s", queueName);
                sender.close();
            }
        });
}

private void handleRabbitToAmqpMessage(ProtonSender sender, RabbitMQMessage rabbitMessage) {
    try {
        // 1. 转换RabbitMQ消息为AMQP消息
        Message amqpMessage = convertRabbitMessageToAmqp(rabbitMessage);

        // 2. 检查发送信用
        if (sender.getCredit() > 0) {
            // 3. 发送消息
            sender.send(amqpMessage);
        } else {
            // 4. 等待信用
            waitForCredit(sender, amqpMessage);
        }

    } catch (Exception e) {
        LOG.errorf(e, "Error converting RabbitMQ message to AMQP");
    }
}
```

#### 流控制实现

**基于信用的流控制**:
```java
public class AmqpFlowController {
    private final ProtonLink link;
    private final FlowSettings settings;
    private final AtomicInteger pendingMessages = new AtomicInteger(0);

    public void onDelivery() {
        int pending = pendingMessages.decrementAndGet();

        // 当待处理消息数量达到下限时，请求更多信用
        if (pending <= settings.minCreditThreshold) {
            int creditsToRequest = settings.bufferSize - pending;
            link.flow(creditsToRequest);
        }
    }

    public boolean canSendMessage() {
        return pendingMessages.get() < settings.bufferSize;
    }

    public void incrementPending() {
        pendingMessages.incrementAndGet();
    }
}
```

### 共享队列检测策略

#### 检测算法实现
```java
private boolean detectSharedQueue(Source source, QueueOptions options) {
    // 1. 检查配置是否启用共享检测
    if (!config.sharedDetection().enabled()) {
        return false;
    }

    // 2. 根据策略进行检测
    return switch (config.sharedDetection().strategy()) {
        case AUTO -> autoDetectShared(source);
        case CAPABILITIES -> detectByCapabilities(source);
        case ADDRESS_HINTS -> detectByAddressHints(source);
        case DISTRIBUTION_MODE -> detectByDistributionMode(source);
        case NEVER -> false;
    };
}

private boolean autoDetectShared(Source source) {
    // 1. 检查能力符号
    if (detectByCapabilities(source)) {
        return true;
    }

    // 2. 检查地址提示
    if (detectByAddressHints(source)) {
        return true;
    }

    // 3. 检查分发模式
    if (detectByDistributionMode(source)) {
        return true;
    }

    return false;
}

private boolean detectByCapabilities(Source source) {
    if (source.getCapabilities() == null) {
        return false;
    }

    Set<String> capabilities = config.sharedDetection().capabilitySymbols();
    return Arrays.stream(source.getCapabilities())
        .map(Symbol::toString)
        .anyMatch(capabilities::contains);
}

private boolean detectByAddressHints(Source source) {
    String address = source.getAddress();
    if (address == null) {
        return false;
    }

    Set<String> hints = config.sharedDetection().addressHints();
    return hints.stream().anyMatch(address::startsWith);
}
```

### 错误处理和恢复

#### 连接错误处理
```java
private void onConnectionClose(ProtonConnection connection) {
    ConnectionContext context = connections.remove(connection);
    if (context != null) {
        LOG.infof("AMQP connection closed: %s", context.containerId());

        // 清理会话和链路
        context.cleanup();
    }
}

private void handleLinkError(ProtonLink link, ErrorCondition error) {
    LOG.errorf("Link error: %s - %s", error.getCondition(), error.getDescription());

    // 关闭链路
    link.close();

    // 清理资源
    LinkContext context = link.attachments().get("link-context", LinkContext.class);
    if (context != null) {
        context.cleanup();
    }
}
```

#### 消息错误处理
```java
private void handleMessageError(LinkContext linkContext, Exception error) {
    LOG.errorf(error, "Error processing message on link: %s", linkContext.link().getName());

    // 根据错误类型决定是否关闭链路
    if (isFatalError(error)) {
        linkContext.link().close();
    }
}

private boolean isFatalError(Exception error) {
    // 判断是否为致命错误
    return error instanceof IOException ||
           error instanceof AuthenticationException ||
           error instanceof AuthorizationException;
}
```

## 📊 性能优化策略

### 1. 缓存优化

#### 三层映射缓存
- **L1缓存**: destination → rule (快速查找)
- **L2缓存**: rule → queueId (规则一致性)
- **L3缓存**: queueId → queueInfo (队列信息)

#### 缓存清理策略
```java
@Scheduled(every = "{relay.queue.cleanup.interval}")
public void cleanupExpiredQueues() {
    long now = timeProvider.currentTimeMillis();
    int cleaned = 0;

    // 清理过期的队列映射
    idToQueueInfo.entrySet().removeIf(entry -> {
        QueueInfo info = entry.getValue();
        if (info.isExpired()) {
            // 删除过期的RabbitMQ队列
            clientManager.deleteQueue(info.queueName());
            cleaned++;
            return true;
        }
        return false;
    });

    if (cleaned > 0) {
        LOG.infof("Cleaned up %d expired queues", cleaned);
    }
}
```

### 2. 连接池管理

#### RabbitMQ连接复用
```java
@ApplicationScoped
public class RabbitMQClientManager {
    private final RabbitMQClient client; // 单例连接

    // 提供共享连接给所有组件使用
    public RabbitMQClient getClient() {
        return client;
    }
}
```

### 3. 异步处理

#### 非阻塞消息处理
```java
private CompletableFuture<Void> handleSend(RelaySession session, StompFrame frame) {
    return CompletableFuture.runAsync(() -> {
        // 异步处理消息发送
        try {
            Destination destination = destinationParser.parse(frame.header("destination"));
            QueueMappingManager.QueueMapping mapping = queueMappingManager.resolveQueue(
                destination.original(), destination.exchange(), destination.routingKey());

            Map<String, Object> properties = messageConverter.extractMessageProperties(frame);
            Buffer body = messageConverter.toVertxBuffer(frame.body());

            clientManager.publish(destination.exchange(), destination.routingKey(), body, properties)
                .whenComplete((result, err) -> {
                    if (err != null) {
                        handleError(session, frame, err);
                    }
                });

        } catch (Exception e) {
            handleError(session, frame, e);
        }
    });
}
```

## 🎯 最佳实践建议

### 1. 配置优化

#### 生产环境配置
```properties
# RabbitMQ连接配置
relay.rabbitmq.automatic-recovery=true
relay.rabbitmq.requested-heartbeat-seconds=30
relay.rabbitmq.network-recovery-interval-seconds=10

# 队列配置
relay.amqp.dynamic-queue-durable=true
relay.amqp.shared-queue-durable=true
relay.amqp.dynamic-queue-idle-ttl-seconds=3600
relay.amqp.shared-idle-ttl-seconds=1800

# 流控制配置
relay.amqp.flow.buffer-size=5000
relay.amqp.flow.min-credit-threshold=100
relay.amqp.flow.resume-credit-threshold=1000
relay.amqp.flow.buffer-overflow-policy=drop-oldest

# STOMP配置
relay.stomp.heartbeat.enabled=true
relay.stomp.heartbeat.send-period=30000
relay.stomp.heartbeat.receive-timeout=60000
relay.stomp.enhancements.acknowledgment.enabled=true
relay.stomp.enhancements.transactions.enabled=true
```

### 2. 监控和运维

#### 关键指标监控
```java
@Component
public class MetricsCollector {
    // 连接指标
    private final Counter connectionAttempts;
    private final Counter connectionErrors;
    private final Gauge activeConnections;

    // 消息指标
    private final Counter messagesReceived;
    private final Counter messagesSent;
    private final Timer messageProcessingTime;

    // 队列指标
    private final Gauge activeQueues;
    private final Gauge queueCacheSize;

    // 错误指标
    private final Counter validationErrors;
    private final Counter processingErrors;
}
```

#### 健康检查实现
```java
@Path("/api/health")
@Produces(MediaType.APPLICATION_JSON)
public class HealthCheckResource {

    @GET
    public Response healthCheck() {
        HealthStatus status = new HealthStatus();

        // 检查RabbitMQ连接
        status.rabbitmqHealthy = clientManager.isConnectionHealthy();
        status.rabbitmqLastOperation = clientManager.getLastSuccessfulOperationTime();

        // 检查队列映射状态
        QueueMappingManager.CacheStats stats = queueMappingManager.getStats();
        status.queueMappings = stats.totalMappings();
        status.expiredMappings = stats.expiredMappings();

        // 检查AMQP端点
        status.amqpEndpointEnabled = config.endpoint().enabled();
        status.activeAmqpConnections = getActiveAmqpConnections();

        // 检查STOMP连接
        status.activeStompConnections = getActiveStompConnections();

        return Response.ok(status).build();
    }
}
```

### 3. 错误处理策略

#### 分层错误处理
```java
// 1. 协议层错误
catch (StompProtocolException e) {
    sendStompError(session, e.getStompError(), e.getMessage());
}

// 2. 业务逻辑错误
catch (IllegalArgumentException e) {
    sendStompError(session, StompError.INVALID_MESSAGE, e.getMessage());
}

// 3. 系统错误
catch (Exception e) {
    LOG.errorf(e, "Unexpected error processing message");
    sendStompError(session, StompError.INTERNAL_SERVER_ERROR, "Internal server error");
}
```

### 4. 安全考虑

#### 连接安全
```java
// 1. 连接速率限制
ConnectionRateLimiter.Decision decision = rateLimiter.tryOpenConnection(sessionId);
if (!decision.allowed()) {
    session.close(new CloseReason(CloseReason.CloseCodes.TRY_AGAIN_LATER, decision.reason()));
    return;
}

// 2. 消息验证
MessageValidator.ValidationResult result = messageValidator.validate(frame);
if (!result.valid()) {
    sendError(session, result.error(), result.message());
    return;
}

// 3. 访问控制
if (!isAuthorized(session, frame)) {
    sendError(session, StompError.NOT_ALLOWED, "Operation not allowed");
    return;
}
```

这个详细的技术文档涵盖了项目的各个方面，从架构设计到具体实现细节，为开发团队提供了全面的技术参考和指导。
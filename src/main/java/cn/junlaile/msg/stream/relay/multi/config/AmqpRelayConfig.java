package cn.junlaile.msg.stream.relay.multi.config;

import cn.junlaile.msg.stream.relay.multi.enums.AmqpSemanticMode;
import cn.junlaile.msg.stream.relay.multi.enums.SharedDetectionStrategy;
import io.smallrye.config.ConfigMapping;
import io.smallrye.config.WithDefault;
import io.smallrye.config.WithName;

import java.util.List;

/**
 * AMQP 中继配置，负责控制链路语义、队列生命周期、流控策略以及端点参数。
 * @author junlaile
 */
@ConfigMapping(prefix = "relay.amqp")
public interface AmqpRelayConfig {

    /**
     * 获取 AMQP 链路语义模式配置。
     *
     * @return 当前语义模式
     */
    @WithName("semantic-mode")
    @WithDefault("legacy")
    AmqpSemanticMode semanticMode();

    /**
     * 获取动态队列声明时使用的名称前缀。
     *
     * @return 动态队列前缀
     */
    @WithName("dynamic-queue-prefix")
    @WithDefault("queue-")
    String dynamicQueuePrefix();

    /**
     * 判断动态声明的队列是否持久化。
     *
     * @return true 表示持久化队列
     */
    @WithName("dynamic-queue-durable")
    @WithDefault("false")
    boolean dynamicQueueDurable();

    /**
     * 判断动态队列是否为独占队列。
     *
     * @return true 表示仅当前连接可见
     */
    @WithName("dynamic-queue-exclusive")
    @WithDefault("false")
    boolean dynamicQueueExclusive();

    /**
     * 指示动态队列在不再使用时是否自动删除。
     *
     * @return true 表示启用自动删除
     */
    @WithName("dynamic-queue-auto-delete")
    @WithDefault("true")
    boolean dynamicQueueAutoDelete();

    /**
     * 获取动态队列空闲存活时间（秒）。
     *
     * @return 空闲 TTL 秒数
     */
    @WithName("dynamic-queue-idle-ttl-seconds")
    @WithDefault("1800")
    int dynamicQueueIdleTtlSeconds();

    /**
     * 获取共享队列声明时使用的名称前缀。
     *
     * @return 共享队列前缀
     */
    @WithName("shared-queue-prefix")
    @WithDefault("amq.relay.shared")
    String sharedQueuePrefix();

    /**
     * 判断共享队列是否持久化。
     *
     * @return true 表示持久化
     */
    @WithName("shared-queue-durable")
    @WithDefault("false")
    boolean sharedQueueDurable();

    /**
     * 指示共享队列在空闲时是否自动删除。
     *
     * @return true 表示自动删除
     */
    @WithName("auto-delete-shared")
    @WithDefault("true")
    boolean autoDeleteShared();

    /**
     * 获取共享队列空闲存活时间（秒）。
     *
     * @return 空闲 TTL 秒数
     */
    @WithName("shared-idle-ttl-seconds")
    @WithDefault("60")
    int sharedIdleTtlSeconds();

    /**
     * 获取共享订阅检测相关配置。
     *
     * @return 共享检测配置
     */
    @WithName("shared-detection")
    SharedDetectionConfig sharedDetection();

    /**
     * 获取流控信用耗尽时的最小阈值。
     *
     * @return 最小信用阈值
     */
    @WithName("flow.min-credit-threshold")
    @WithDefault("5")
    int flowMinCreditThreshold();

    /**
     * 获取恢复授予信用的阈值。
     *
     * @return 恢复信用阈值
     */
    @WithName("flow.resume-credit-threshold")
    @WithDefault("20")
    int flowResumeCreditThreshold();

    /**
     * 获取内部消息缓冲区大小。
     *
     * @return 缓冲区容量
     */
    @WithName("flow.buffer-size")
    @WithDefault("1000")
    int flowBufferSize();

    /**
     * 获取缓冲区溢出处理策略。
     *
     * @return 溢出策略标识
     */
    @WithName("flow.buffer-overflow-policy")
    @WithDefault("drop-oldest")
    String flowBufferOverflowPolicy();

    /**
     * 获取持久化队列相关配置。
     *
     * @return 持久化队列配置
     */
    @WithName("persistent")
    PersistentQueueConfig persistent();

    // Endpoint configuration
    @WithName("endpoint")
    EndpointConfig endpoint();

    interface SharedDetectionConfig {

        /**
         * 指示是否启用共享订阅检测。
         *
         * @return true 表示开启检测
         */
        @WithName("enabled")
        @WithDefault("true")
        boolean enabled();

        /**
         * 获取共享订阅检测策略。
         *
         * @return 检测策略
         */
        @WithName("strategy")
        @WithDefault("auto")
        SharedDetectionStrategy strategy();

        /**
         * 获取用于判断共享订阅的地址命名提示。
         *
         * @return 地址提示列表
         */
        @WithName("address-hints")
        @WithDefault("shared:,broadcast:,relay.shared:,amq.relay.shared")
        List<String> addressHints();

        /**
         * 获取共享订阅判断使用的能力符号集合。
         *
         * @return 能力符号列表
         */
        @WithName("capability-symbols")
        @WithDefault("queue-shared,shared,shared-subscription")
        List<String> capabilitySymbols();

        /**
         * 获取可视为共享的分发模式集合。
         *
         * @return 分发模式列表
         */
        @WithName("distribution-modes")
        @WithDefault("copy,shared")
        List<String> distributionModes();
    }

    interface PersistentQueueConfig {

        /**
         * 指示是否启用持久化队列属性支持。
         *
         * @return true 表示启用
         */
        @WithName("enabled")
        @WithDefault("true")
        boolean enabled();

        /**
         * 获取匹配持久化队列的名称模式。
         *
         * @return 队列名称模式列表
         */
        @WithName("name-patterns")
        @WithDefault("*")
        List<String> namePatterns();

        /**
         * 指定匹配到的队列默认是否持久化。
         *
         * @return true 表示默认持久化
         */
        @WithName("default-durable")
        @WithDefault("true")
        boolean defaultDurable();

        /**
         * 指定匹配到的队列默认是否独占。
         *
         * @return true 表示默认独占
         */
        @WithName("default-exclusive")
        @WithDefault("false")
        boolean defaultExclusive();

        /**
         * 指定匹配到的队列默认是否自动删除。
         *
         * @return true 表示默认自动删除
         */
        @WithName("default-auto-delete")
        @WithDefault("false")
        boolean defaultAutoDelete();

        /**
         * 判断是否允许客户端属性覆盖默认队列属性。
         *
         * @return true 表示允许覆盖
         */
        @WithName("allow-attribute-override")
        @WithDefault("true")
        boolean allowAttributeOverride();
    }

    interface EndpointConfig {
        /**
         * 是否启用 AMQP 1.0 中继端点。
         *
         * @return true 表示启动时在端口上开始监听
         */
        @WithName("enabled")
        @WithDefault("true")
        boolean enabled();

        /**
         * 监听的主机地址。
         *
         * @return 主机名或 IP，默认 0.0.0.0
         */
        @WithName("host")
        @WithDefault("0.0.0.0")
        String host();

        /**
         * 监听使用的端口号。
         *
         * @return 端口号，默认 5673
         */
        @WithName("port")
        @WithDefault("5673")
        int port();

        /**
         * 客户端空闲超时时间，单位为秒。
         *
         * @return 超时时间（秒），默认 60
         */
        @WithName("idle-timeout-seconds")
        @WithDefault("60")
        int idleTimeoutSeconds();

        /**
         * 每个发送方默认授予的流控信用数。
         *
         * @return 信用数量，默认 50
         */
        @WithName("initial-credits")
        @WithDefault("50")
        int initialCredits();
    }
}

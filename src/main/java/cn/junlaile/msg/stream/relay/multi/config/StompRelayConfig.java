package cn.junlaile.msg.stream.relay.multi.config;

import io.smallrye.config.ConfigMapping;
import io.smallrye.config.WithDefault;
import io.smallrye.config.WithName;

/**
 * STOMP 中继相关配置映射，用于处理心跳协商和协议增强开关等行为。
 * @author junlaile
 */
@ConfigMapping(prefix = "relay.stomp")
public interface StompRelayConfig {

    /**
     * 获取 STOMP 心跳配置。
     *
     * @return 心跳配置对象
     */
    @WithName("heartbeat")
    HeartbeatConfig heartbeat();

    /**
     * 获取 STOMP 协议增强功能开关配置。
     *
     * @return 增强功能开关集合
     */
    @WithName("enhancements")
    EnhancementToggles enhancements();

    interface HeartbeatConfig {

        /**
         * 指示是否启用 STOMP 心跳功能。
         *
         * @return true 表示启用
         */
        @WithName("enabled")
        @WithDefault("false")
        boolean enabled();

        /**
         * 服务器发起心跳之间的最小毫秒间隔。
         */
        @WithName("send-period")
        @WithDefault("5000")
        long sendPeriodMillis();

        /**
         * 服务器期望的客户端心跳最小间隔（毫秒）。
         */
        @WithName("receive-timeout")
        @WithDefault("60000")
        long receiveTimeoutMillis();

        /**
         * 清理心跳状态的调度周期。
         */
        @WithName("check-interval")
        @WithDefault("1000")
        long checkIntervalMillis();
    }

    interface EnhancementToggles {

        /**
         * 指示是否启用增强心跳逻辑。
         *
         * @return true 表示启用
         */
        @WithName("heartbeat.enabled")
        @WithDefault("false")
        boolean heartbeatEnabled();

        /**
         * 指示是否启用增强确认处理。
         *
         * @return true 表示启用
         */
        @WithName("acknowledgment.enabled")
        @WithDefault("false")
        boolean acknowledgmentEnabled();

        /**
         * 指示是否启用事务支持。
         *
         * @return true 表示启用
         */
        @WithName("transactions.enabled")
        @WithDefault("false")
        boolean transactionsEnabled();

        /**
         * 指示是否使用标准化错误响应格式。
         *
         * @return true 表示启用
         */
        @WithName("standard-errors.enabled")
        @WithDefault("true")
        boolean standardErrorsEnabled();

        /**
         * 指示是否为客户端提供 RECEIPT 支持。
         *
         * @return true 表示启用
         */
        @WithName("receipt.enabled")
        @WithDefault("false")
        boolean receiptEnabled();

        /**
         * 指示是否启用版本兼容性辅助功能。
         *
         * @return true 表示启用
         */
        @WithName("version-compatibility.enabled")
        @WithDefault("false")
        boolean versionCompatibilityEnabled();

        /**
         * 指示是否向 STOMP 帧补充消息属性映射。
         *
         * @return true 表示启用
         */
        @WithName("message-properties.enabled")
        @WithDefault("false")
        boolean messagePropertiesEnabled();

        /**
         * 指示是否启用主题相关增强能力。
         *
         * @return true 表示启用
         */
        @WithName("topic-support.enabled")
        @WithDefault("false")
        boolean topicSupportEnabled();
    }
}

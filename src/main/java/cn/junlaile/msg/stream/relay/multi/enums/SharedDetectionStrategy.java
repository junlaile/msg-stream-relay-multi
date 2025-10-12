package cn.junlaile.msg.stream.relay.multi.enums;

/**
 * 用于在创建内部 RabbitMQ 绑定时判断 AMQP 链路是否视为共享订阅的策略。
 * @author junlaile
 */
public enum SharedDetectionStrategy {
    /**
     * 优先使用能力声明检测，若失败则回退到地址提示。
     */
    AUTO,
    /**
     * 仅依赖 AMQP 链路的能力与分发模式元数据。
     */
    CAPABILITIES,
    /**
     * 根据地址命名约定推断是否共享。
     */
    ADDRESS_HINT
}

package cn.junlaile.msg.stream.relay.multi.enums;

/**
 * 控制 AMQP 链路解析语义的模式。
 * LEGACY 保持历史行为（客户端 sender = 订阅），STANDARD 与 AMQP 1.0 语义对齐（客户端 receiver = 订阅）。
 * @author junlaile
 */
public enum AmqpSemanticMode {
    LEGACY,
    STANDARD;

    public boolean isLegacy() {
        return this == LEGACY;
    }

    public boolean isStandard() {
        return this == STANDARD;
    }
}

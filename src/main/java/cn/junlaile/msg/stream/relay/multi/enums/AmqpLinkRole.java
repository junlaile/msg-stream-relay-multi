package cn.junlaile.msg.stream.relay.multi.enums;

/**
 * 在考虑语义模式后，描述 AMQP 链路在中继中的逻辑角色。
 * @author junlaile
 */
public enum AmqpLinkRole {
    /** 客户端通过中继向 RabbitMQ 发送消息。 */
    INBOUND_PUBLISH,
    /** 客户端通过中继从 RabbitMQ 接收消息。 */
    OUTBOUND_SUBSCRIBE;
}

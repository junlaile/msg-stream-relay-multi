package cn.junlaile.msg.stream.relay.multi.enums;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;

/**
 * 枚举中继在发送 ERROR 帧时使用的常见 STOMP 错误码，便于下游客户端稳定响应。
 * @author junlaile
 */
public enum StompError {

    MALFORMED_FRAME("malformed-frame", "STOMP frame could not be parsed"),
    UNSUPPORTED_COMMAND("unsupported-command", "Command is not supported"),
    BROKER_UNAVAILABLE("broker-unavailable", "Unable to reach RabbitMQ"),
    HEARTBEAT_TIMEOUT("heartbeat-timeout", "Heartbeat timeout"),
    NOT_CONNECTED("not-connected", "CONNECT frame required before using this command"),
    INVALID_DESTINATION("invalid-destination", "Destination header is invalid"),
    INVALID_MESSAGE("invalid-message", "Message format or content is invalid"),
    DUPLICATE_SUBSCRIPTION("duplicate-subscription", "Subscription id already in use"),
    SUBSCRIPTION_FAILED("subscription-failed", "Failed to create subscription"),
    MISSING_HEADER("missing-header", "Required header is missing"),
    MISSING_SUBSCRIPTION_ID("missing-subscription-id", "id or subscription header is required"),
    UNKNOWN_SUBSCRIPTION("unknown-subscription", "Subscription not found"),
    PUBLISH_FAILED("publish-failed", "Publishing to destination failed"),
    SUBSCRIPTION_RECOVERY_FAILED("subscription-recovery-failed", "Failed to recover consumer"),
    MISSING_ACK_HEADERS("missing-ack-headers", "ACK frame missing required headers"),
    MISSING_NACK_HEADERS("missing-nack-headers", "NACK frame missing required headers"),
    MISSING_RECEIPT_ID("missing-receipt-id", "RECEIPT frame requires receipt-id header"),
    MISSING_TRANSACTION_HEADER("missing-transaction-header", "transaction header is required"),
    TRANSACTION_ALREADY_ACTIVE("transaction-already-active", "Transaction already active"),
    TRANSACTION_NOT_FOUND("transaction-not-found", "Transaction not found"),
    TRANSACTION_FAILED("transaction-failed", "Transaction failed to complete"),
    TOO_MANY_REQUESTS("too-many-requests", "Rate limit exceeded"),
    INTERNAL_ERROR("internal-error", "Internal server error");

    private final String code;
    private final String defaultMessage;

    StompError(String code, String defaultMessage) {
        this.code = code;
        this.defaultMessage = defaultMessage;
    }

    public String code() {
        return code;
    }

    public String defaultMessage() {
        return defaultMessage;
    }

    /**
     * 为 ERROR 帧构建头部信息，可包含可选的 receipt-id。
     *
     * @param receiptId 触发帧携带的可选 receipt 标识
     * @return 不可变的 STOMP 头部映射
     */
    public Map<String, String> headers(String receiptId) {
        Map<String, String> headers = new LinkedHashMap<>();
        headers.put("message", code);
        headers.put("content-type", "text/plain");
        if (receiptId != null && !receiptId.isEmpty()) {
            headers.put("receipt-id", receiptId);
        }
        return Map.copyOf(headers);
    }

    /**
     * 生成 ERROR 帧的最终正文内容。
     *
     * @param details 可选的错误详情
     * @return 错误正文字符串
     */
    public String body(String details) {
        return Objects.requireNonNullElse(details, defaultMessage);
    }
}
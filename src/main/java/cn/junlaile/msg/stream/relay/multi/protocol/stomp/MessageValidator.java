package cn.junlaile.msg.stream.relay.multi.protocol.stomp;

import cn.junlaile.msg.stream.relay.multi.common.SystemConstants;
import cn.junlaile.msg.stream.relay.multi.enums.StompError;
import jakarta.enterprise.context.ApplicationScoped;

import java.nio.charset.StandardCharsets;
import java.util.Map;
import java.util.Set;

/**
 * STOMP 消息校验器，负责检查命令、头部及消息体是否符合中继约束。
 */
@ApplicationScoped
public class MessageValidator {

    private static final int MAX_HEADER_COUNT = SystemConstants.STOMP_MAX_HEADER_COUNT;
    private static final int MAX_HEADER_VALUE_LENGTH = SystemConstants.STOMP_MAX_HEADER_VALUE_LENGTH;
    private static final int MAX_BODY_BYTES = SystemConstants.STOMP_MAX_BODY_BYTES;

    private static final Set<String> CONTENT_TYPES = Set.of(
        "text/plain",
        "text/json",
        "application/json",
        "application/xml",
        "text/xml",
        "application/octet-stream"
    );

    /**
     * 校验传入的 STOMP 帧是否满足协议要求。
     *
     * @param frame 待校验的 STOMP 帧
     * @return 校验结果，包含是否通过及错误信息
     */
    public ValidationResult validate(StompFrame frame) {
        if (frame == null || frame.command() == null || frame.command().isBlank()) {
            return ValidationResult.createInvalid(StompError.INVALID_MESSAGE, "Missing STOMP command");
        }

        Map<String, String> headers = frame.headers();
        if (headers.size() > MAX_HEADER_COUNT) {
            return ValidationResult.createInvalid(StompError.INVALID_MESSAGE, "Too many headers");
        }

        for (Map.Entry<String, String> entry : headers.entrySet()) {
            if (!isValidHeaderName(entry.getKey())) {
                return ValidationResult.createInvalid(StompError.INVALID_MESSAGE, "Invalid header name: " + entry.getKey());
            }
            if (entry.getValue() != null && entry.getValue().length() > MAX_HEADER_VALUE_LENGTH) {
                return ValidationResult.createInvalid(StompError.INVALID_MESSAGE, "Header value too long: " + entry.getKey());
            }
        }

        String body = frame.body();
        if (body != null && body.getBytes(StandardCharsets.UTF_8).length > MAX_BODY_BYTES) {
            return ValidationResult.createInvalid(StompError.INVALID_MESSAGE, "Message body exceeds allowed size");
        }

        String command = frame.command().toUpperCase();
        if (command.equals("SEND") || command.equals("SUBSCRIBE")) {
            String destination = frame.header("destination");
            if (destination == null || destination.isBlank()) {
                return ValidationResult.createInvalid(StompError.MISSING_HEADER, "Destination header required");
            }
        }

        if (command.equals("ACK") || command.equals("NACK")) {
            if (frame.header("subscription") == null || frame.header("message-id") == null) {
                return ValidationResult.createInvalid(StompError.MISSING_HEADER, "subscription and message-id headers required");
            }
        }

        String contentType = frame.header("content-type");
        if (contentType != null && !CONTENT_TYPES.contains(contentType)) {
            return ValidationResult.createInvalid(StompError.INVALID_MESSAGE, "Content type not allowed: " + contentType);
        }

        return ValidationResult.createValid();
    }

    /**
     * 判断头部名称是否只包含 ASCII 可显示字符。
     *
     * @param name 头部名称
     * @return true 表示头部名称合法
     */
    private boolean isValidHeaderName(String name) {
        if (name == null || name.isBlank()) {
            return false;
        }
        for (int i = 0; i < name.length(); i++) {
            char c = name.charAt(i);
            if (c < 0x21 || c > 0x7E) {
                return false;
            }
        }
        return true;
    }

    /**
     * 表示 STOMP 消息校验的结果。
     *
     * @param valid 是否通过校验
     * @param error 失败时对应的错误枚举
     * @param message 失败时的详细说明
     */
    public record ValidationResult(boolean valid, StompError error, String message) {
        private static final ValidationResult VALID = new ValidationResult(true, null, null);

        /**
         * 创建一个表示校验通过的结果。
         *
         * @return 复用的成功结果实例
         */
        public static ValidationResult createValid() {
            return VALID;
        }

        /**
         * 创建一个表示校验失败的结果。
         *
         * @param error 错误枚举
         * @param message 错误描述
         * @return 新的失败结果
         */
        public static ValidationResult createInvalid(StompError error, String message) {
            return new ValidationResult(false, error, message);
        }
    }
}

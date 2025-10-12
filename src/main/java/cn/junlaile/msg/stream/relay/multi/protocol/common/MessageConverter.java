package cn.junlaile.msg.stream.relay.multi.protocol.common;

import cn.junlaile.msg.stream.relay.multi.protocol.stomp.StompFrame;
import io.vertx.core.buffer.Buffer;
import io.vertx.core.json.JsonArray;
import io.vertx.core.json.JsonObject;
import io.vertx.rabbitmq.RabbitMQMessage;
import org.jboss.logging.Logger;

import java.nio.charset.StandardCharsets;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;

/**
 * 通用的消息转换工具类
 * 提供各种消息格式之间的转换功能
 * @author junlaile
 */
public class MessageConverter {

    private static final Logger LOG = Logger.getLogger(MessageConverter.class);

    /**
     * 将任意对象转换为 Vert.x Buffer
     *
     * @param payload 要转换的对象
     * @return Buffer 对象，如果 payload 为 null 则返回空 Buffer
     */
    public static Buffer toVertxBuffer(Object payload) {
        if (payload == null) {
            return Buffer.buffer();
        }
        if (payload instanceof Buffer buffer) {
            return buffer;
        }
        if (payload instanceof io.vertx.mutiny.core.buffer.Buffer mutinyBuffer) {
            return mutinyBuffer.getDelegate();
        }
        if (payload instanceof byte[] bytes) {
            return Buffer.buffer(bytes);
        }
        if (payload instanceof String text) {
            return Buffer.buffer(text, StandardCharsets.UTF_8.name());
        }
        if (payload instanceof JsonObject json) {
            return Buffer.buffer(json.encode());
        }
        if (payload instanceof JsonArray array) {
            return Buffer.buffer(array.encode());
        }
        return Buffer.buffer(payload.toString(), StandardCharsets.UTF_8.name());
    }

    /**
     * 将任意对象转换为 Mutiny Buffer
     *
     * @param payload 要转换的对象
     * @return Mutiny Buffer 对象
     */
    public static io.vertx.mutiny.core.buffer.Buffer toMutinyBuffer(Object payload) {
        Buffer vertxBuffer = toVertxBuffer(payload);
        return io.vertx.mutiny.core.buffer.Buffer.newInstance(vertxBuffer);
    }

    /**
     * 将 Buffer 转换为字节数组
     *
     * @param buffer Buffer 对象
     * @return 字节数组，如果 buffer 为 null 则返回空数组
     */
    public static byte[] toByteArray(Buffer buffer) {
        if (buffer == null) {
            return new byte[0];
        }
        return buffer.getBytes();
    }

    /**
     * 将 Buffer 转换为字符串
     *
     * @param buffer Buffer 对象
     * @return 字符串，使用 UTF-8 编码
     */
    public static String toString(Buffer buffer) {
        if (buffer == null) {
            return "";
        }
        return buffer.toString(StandardCharsets.UTF_8);
    }

    /**
     * 将字符串转换为 Buffer
     *
     * @param text 文本字符串
     * @return Buffer 对象
     */
    public static Buffer fromString(String text) {
        if (text == null) {
            return Buffer.buffer();
        }
        return Buffer.buffer(text, StandardCharsets.UTF_8.name());
    }

    /**
     * 将字节数组转换为 Buffer
     *
     * @param bytes 字节数组
     * @return Buffer 对象
     */
    public static Buffer fromByteArray(byte[] bytes) {
        if (bytes == null) {
            return Buffer.buffer();
        }
        return Buffer.buffer(bytes);
    }

    /**
     * 安全地从 JsonObject 中获取字符串值
     *
     * @param json JsonObject 对象
     * @param key 键名
     * @return 字符串值，如果不存在或为空则返回 null
     */
    public static String safeGetString(JsonObject json, String key) {
        if (json == null || key == null) {
            return null;
        }
        String value = json.getString(key);
        return (value != null && !value.isBlank()) ? value : null;
    }

    /**
     * 安全地从 JsonObject 中获取字符串值，支持多个键名
     *
     * @param json JsonObject 对象
     * @param keys 键名数组，按优先级顺序
     * @return 第一个找到的非空字符串值，如果都不存在则返回 null
     */
    public static String safeGetString(JsonObject json, String... keys) {
        if (json == null || keys == null) {
            return null;
        }
        for (String key : keys) {
            String value = safeGetString(json, key);
            if (value != null) {
                return value;
            }
        }
        return null;
    }

    /**
     * 判断字符串是否为空或仅包含空白字符
     *
     * @param value 字符串值
     * @return true 如果字符串为 null、空或仅包含空白字符
     */
    public static boolean isBlank(String value) {
        return value == null || value.isBlank();
    }

    /**
     * 判断字符串是否非空且包含非空白字符
     *
     * @param value 字符串值
     * @return true 如果字符串非 null 且包含非空白字符
     */
    public static boolean isNotBlank(String value) {
        return value != null && !value.isBlank();
    }

    /**
     * 从 STOMP SEND 帧中提取 RabbitMQ 消息属性映射。
     *
     * @param frame 传入的 STOMP 帧
     * @return 属性映射，永不为 null
     */
    public static Map<String, Object> extractMessageProperties(StompFrame frame) {
        Map<String, Object> properties = new LinkedHashMap<>();
        if (frame == null) {
            return properties;
        }

        copyIfPresent(frame, properties, "content-type", "contentType");
        parseInteger(frame, properties, "priority");
        parsePersistent(frame, properties);
        parseLong(frame, properties, "expiration");
        copyIfPresent(frame, properties, "message-id", "messageId");
        copyIfPresent(frame, properties, "reply-to", "replyTo");
        copyIfPresent(frame, properties, "correlation-id", "correlationId");
        parseLong(frame, properties, "timestamp");

        frame.headers().forEach((key, value) -> {
            if (key != null && key.startsWith("x-") && isNotBlank(value)) {
                properties.put(key, value);
            }
        });
        return properties;
    }

    /**
     * 将 RabbitMQ 消息属性转换为 MESSAGE 帧可用的 STOMP 头部。
     *
     * @param message RabbitMQ 消息
     * @return 头部映射，永不为 null
     */
    public static Map<String, String> convertToStompHeaders(RabbitMQMessage message) {
        Map<String, String> headers = new LinkedHashMap<>();
        if (message == null || message.properties() == null) {
            return headers;
        }
        // Convert BasicProperties to JsonObject
        com.rabbitmq.client.BasicProperties basicProps = message.properties();
        JsonObject props = new JsonObject();
        if (basicProps.getContentType() != null) {
            props.put("contentType", basicProps.getContentType());
        }
        if (basicProps.getMessageId() != null) {
            props.put("messageId", basicProps.getMessageId());
        }
        if (basicProps.getReplyTo() != null) {
            props.put("replyTo", basicProps.getReplyTo());
        }
        if (basicProps.getCorrelationId() != null) {
            props.put("correlationId", basicProps.getCorrelationId());
        }
        if (basicProps.getPriority() != null) {
            props.put("priority", basicProps.getPriority());
        }
        if (basicProps.getDeliveryMode() != null) {
            props.put("deliveryMode", basicProps.getDeliveryMode());
        }
        if (basicProps.getExpiration() != null) {
            props.put("expiration", basicProps.getExpiration());
        }
        if (basicProps.getTimestamp() != null) {
            props.put("timestamp", basicProps.getTimestamp().getTime());
        }
        // Add custom headers
        if (basicProps.getHeaders() != null) {
            basicProps.getHeaders().forEach(props::put);
        }
        copyIfPresent(props, headers, "contentType", "content-type");
        copyIfPresent(props, headers, "messageId", "message-id");
        copyIfPresent(props, headers, "replyTo", "reply-to");
        copyIfPresent(props, headers, "correlationId", "correlation-id");
        putNumber(props, headers, "priority");
        putBoolean(props, headers, "deliveryMode", "persistent");
        putNumber(props, headers, "expiration");
        putNumber(props, headers, "timestamp");

        props.forEach(entry -> {
            String key = entry.getKey();
            Object value = entry.getValue();
            if (key != null && key.startsWith("x-") && value != null) {
                headers.put(key, Objects.toString(value));
            }
        });
        return headers;
    }

    private static void copyIfPresent(StompFrame frame, Map<String, Object> target, String header, String property) {
        String value = frame.header(header);
        if (isNotBlank(value)) {
            target.put(property, value);
        }
    }

    private static void parseInteger(StompFrame frame, Map<String, Object> target, String header) {
        String value = frame.header(header);
        if (isNotBlank(value)) {
            try {
                target.put(header, Integer.parseInt(value.trim()));
            } catch (NumberFormatException e) {
                LOG.debugf("Invalid integer header %s=%s", header, value);
            }
        }
    }

    private static void parsePersistent(StompFrame frame, Map<String, Object> target) {
        String value = frame.header("persistent");
        if (isNotBlank(value)) {
            String normalized = value.trim().toLowerCase(Locale.ROOT);
            target.put("deliveryMode", ("true".equals(normalized) || "1".equals(normalized)) ? 2 : 1);
        }
    }

    private static void parseLong(StompFrame frame, Map<String, Object> target, String header) {
        String value = frame.header(header);
        if (isNotBlank(value)) {
            try {
                target.put(header, Long.parseLong(value.trim()));
            } catch (NumberFormatException e) {
                LOG.debugf("Invalid long header %s=%s", header, value);
            }
        }
    }

    private static void copyIfPresent(JsonObject source, Map<String, String> target, String property, String header) {
        if (source.containsKey(property) && source.getValue(property) != null) {
            target.put(header, Objects.toString(source.getValue(property)));
        }
    }

    private static void putNumber(JsonObject source, Map<String, String> target, String property) {
        if (source.containsKey(property) && source.getValue(property) != null) {
            Object value = source.getValue(property);
            if (value instanceof Number number) {
                target.put(property, Long.toString(number.longValue()));
            } else {
                target.put(property, value.toString());
            }
        }
    }

    private static void putBoolean(JsonObject source, Map<String, String> target, String property, String header) {
        if (!source.containsKey(property) || source.getValue(property) == null) {
            return;
        }
        Object value = source.getValue(property);
        if (value instanceof Number number) {
            target.put(header, number.intValue() == 2 ? "true" : "false");
        } else if (value instanceof Boolean bool) {
            target.put(header, Boolean.toString(bool));
        } else {
            target.put(header, value.toString());
        }
    }

    private MessageConverter() {
        // 工具类，不允许实例化
    }
}

package cn.junlaile.msg.stream.relay.multi.protocol.amqp;

import cn.junlaile.msg.stream.relay.multi.rabbit.QueueAttributes;
import org.apache.qpid.proton.amqp.Symbol;
import org.apache.qpid.proton.amqp.messaging.Source;

import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.regex.Pattern;

/**
 * 提供持久化队列检测与队列属性解析的通用辅助方法，便于在端点与测试复用。
 * @author junlaile
 */
final class PersistentQueueSupport {

    private PersistentQueueSupport() {
    }

    /**
     * 从 AMQP Source 描述中提取队列扩展属性。
     *
     * @param source AMQP dynamic node 信息
     * @return 队列扩展属性对象
     */
    @SuppressWarnings("unchecked")
    static QueueAttributes extractQueueAttributes(Source source) {
        if (source == null) {
            return QueueAttributes.empty();
        }
        Map<Symbol, Object> properties = (Map<Symbol, Object>) source.getDynamicNodeProperties();
        if (properties == null || properties.isEmpty()) {
            return QueueAttributes.empty();
        }

        QueueAttributes.Builder builder = QueueAttributes.builder();
        builder.messageTtl(coerceToLong(readProperty(properties, "x-message-ttl")));
        builder.maxLength(coerceToLong(readProperty(properties, "x-max-length")));
        builder.maxLengthBytes(coerceToLong(readProperty(properties, "x-max-length-bytes")));
        builder.overflowMode(coerceToString(readProperty(properties, "x-overflow")));
        builder.deadLetterExchange(coerceToString(readProperty(properties, "x-dead-letter-exchange")));
        builder.deadLetterRoutingKey(coerceToString(readProperty(properties, "x-dead-letter-routing-key")));
        builder.maxPriority(coerceToInteger(readProperty(properties, "x-max-priority")));

        Object queueMode = readProperty(properties, "x-queue-mode");
        if (queueMode instanceof CharSequence mode) {
            builder.lazyMode("lazy".equalsIgnoreCase(mode.toString()));
        } else if (queueMode instanceof Boolean bool) {
            builder.lazyMode(bool);
        }

        return builder.build();
    }

    /**
     * 判断队列名称是否匹配持久化配置的通配模式。
     *
     * @param queueName 队列名称
     * @param patterns 名称模式列表，支持 * 通配
     * @return true 表示匹配
     */
    static boolean matchesPersistentPattern(String queueName, List<String> patterns) {
        if (queueName == null || queueName.isBlank()) {
            return false;
        }
        List<String> effectivePatterns = patterns == null ? Collections.emptyList() : patterns;
        if (effectivePatterns.isEmpty()) {
            return true;
        }
        for (String pattern : effectivePatterns) {
            if (pattern == null || pattern.isBlank()) {
                continue;
            }
            String trimmed = pattern.trim();
            if ("*".equals(trimmed)) {
                return true;
            }
            if (!trimmed.contains("*")) {
                if (queueName.equals(trimmed)) {
                    return true;
                }
                continue;
            }

            String regex = buildRegexFromWildcard(trimmed);
            if (Pattern.matches(regex, queueName)) {
                return true;
            }
        }
        return false;
    }

    /**
     * 从属性映射中读取指定键的值，支持 Symbol 与字符串键。
     *
     * @param properties 动态节点属性集合
     * @param key 属性键名称
     * @return 找到的值，找不到返回 null
     */
    private static Object readProperty(Map<Symbol, Object> properties, String key) {
        Symbol symbol = Symbol.getSymbol(key);
        Object value = properties.get(symbol);
        if (value != null) {
            return value;
        }
        for (Map.Entry<Symbol, Object> entry : properties.entrySet()) {
            if (entry.getKey() != null && Objects.equals(entry.getKey().toString(), key)) {
                return entry.getValue();
            }
        }
        return null;
    }

    /**
     * 将对象转换为 Long 类型，如果无法转换则返回 null。
     *
     * @param value 原始值
     * @return 转换结果或 null
     */
    private static Long coerceToLong(Object value) {
        if (value == null) {
            return null;
        }
        if (value instanceof Number number) {
            return number.longValue();
        }
        if (value instanceof CharSequence sequence) {
            try {
                return Long.parseLong(sequence.toString().trim());
            } catch (NumberFormatException ignore) {
                return null;
            }
        }
        return null;
    }

    /**
     * 将对象转换为 Integer 类型，如果无法转换则返回 null。
     *
     * @param value 原始值
     * @return 转换结果或 null
     */
    private static Integer coerceToInteger(Object value) {
        if (value == null) {
            return null;
        }
        if (value instanceof Number number) {
            return number.intValue();
        }
        if (value instanceof CharSequence sequence) {
            try {
                return Integer.parseInt(sequence.toString().trim());
            } catch (NumberFormatException ignore) {
                return null;
            }
        }
        return null;
    }

    /**
     * 将对象转换为字符串，空白字符串会被视为 null。
     *
     * @param value 原始值
     * @return 转换结果或 null
     */
    private static String coerceToString(Object value) {
        if (value == null) {
            return null;
        }
        if (value instanceof CharSequence sequence) {
            String str = sequence.toString().trim();
            return str.isEmpty() ? null : str;
        }
        return value.toString();
    }

    /**
     * 将带 * 的模式转换为可用于匹配的正则表达式。
     *
     * @param pattern 包含零个或多个 * 的模式
     * @return 正则表达式字符串
     */
    private static String buildRegexFromWildcard(String pattern) {
        StringBuilder regex = new StringBuilder();
        String[] parts = pattern.split("\\*", -1);
        for (int i = 0; i < parts.length; i++) {
            regex.append(Pattern.quote(parts[i]));
            if (i < parts.length - 1) {
                regex.append(".*");
            }
        }
        return regex.toString();
    }
}

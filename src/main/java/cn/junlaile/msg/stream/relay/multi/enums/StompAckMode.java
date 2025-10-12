package cn.junlaile.msg.stream.relay.multi.enums;

import java.util.Locale;

/**
 * 中继支持的 STOMP 确认模式枚举。
 * @author junlaile
 */
public enum StompAckMode {

    AUTO("auto"),
    CLIENT("client"),
    CLIENT_INDIVIDUAL("client-individual");

    private final String headerValue;

    StompAckMode(String headerValue) {
        this.headerValue = headerValue;
    }

    public String headerValue() {
        return headerValue;
    }

    public static StompAckMode fromHeader(String value) {
        if (value == null || value.isBlank()) {
            return AUTO;
        }
        String normalized = value.trim().toLowerCase(Locale.ROOT).replace('_', '-');
        for (StompAckMode mode : values()) {
            if (mode.headerValue.equals(normalized)) {
                return mode;
            }
        }
        return AUTO;
    }
}
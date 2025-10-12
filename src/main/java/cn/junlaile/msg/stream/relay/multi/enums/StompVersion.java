package cn.junlaile.msg.stream.relay.multi.enums;

import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.Locale;
import java.util.Set;

/**
 * 用于协商的 STOMP 协议版本枚举。
 *
 * @author junlaile
 * @date 2025-10-12
 */
public enum StompVersion {

    V1_2("1.2", true, true),
    V1_1("1.1", true, true),
    V1_0("1.0", false, false);

    private final String version;
    private final boolean supportsHeartbeat;
    private final boolean supportsReceipts;

    StompVersion(String version, boolean supportsHeartbeat, boolean supportsReceipts) {
        this.version = version;
        this.supportsHeartbeat = supportsHeartbeat;
        this.supportsReceipts = supportsReceipts;
    }

    public String version() {
        return version;
    }

    public boolean supportsHeartbeat() {
        return supportsHeartbeat;
    }

    public boolean supportsReceipts() {
        return supportsReceipts;
    }

    public static Set<String> supportedVersionStrings() {
        Set<String> versions = new LinkedHashSet<>();
        Arrays.stream(values()).forEach(v -> versions.add(v.version()));
        return Collections.unmodifiableSet(versions);
    }

    public static StompVersion fromHeader(String value) {
        if (value == null) {
            return V1_2;
        }
        String normalized = value.trim().toLowerCase(Locale.ROOT);
        return switch (normalized) {
            case "1.0" -> V1_0;
            case "1.1" -> V1_1;
            default -> V1_2;
        };
    }
}
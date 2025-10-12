package cn.junlaile.msg.stream.relay.multi.common;

/**
 * 系统公共常量类
 * 统一管理项目中的魔数和常量，提高代码可维护性
 * @author junlaile
 */
public interface SystemConstants {
    // 时间相关常量
    long MILLISECONDS_PER_SECOND = 1000L;

    // 连接和限流相关常量
    int DEFAULT_MAX_CONNECTIONS = 1000;
    int DEFAULT_MAX_MESSAGES_PER_SESSION = 100;
    int DEFAULT_MAX_MESSAGES_GLOBAL = 5000;
    long RATE_LIMIT_WINDOW_MS = 1000L;

    // STOMP 协议相关常量
    int STOMP_MAX_HEADER_COUNT = 512;
    int STOMP_MAX_HEADER_VALUE_LENGTH = 8192;
    // 10MB
    int STOMP_MAX_BODY_BYTES = 10 * 1024 * 1024;
}

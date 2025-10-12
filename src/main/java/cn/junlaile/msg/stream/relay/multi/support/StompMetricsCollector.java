package cn.junlaile.msg.stream.relay.multi.support;

import cn.junlaile.msg.stream.relay.multi.enums.StompError;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.Timer;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.inject.Inject;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicInteger;

@ApplicationScoped
public class StompMetricsCollector {

    private final MeterRegistry meterRegistry;
    private final AtomicInteger activeConnections;
    private final Map<String, Timer> commandTimers = new ConcurrentHashMap<>();

    @Inject
    public StompMetricsCollector(MeterRegistry meterRegistry) {
        this.meterRegistry = meterRegistry;
        this.activeConnections = meterRegistry.gauge("stomp.clients.active", new AtomicInteger(0));
    }

    /**
     * 记录一次连接尝试，用于观测客户端连接频率。
     */
    public void recordConnectionAttempt() {
        meterRegistry.counter("stomp.clients.connection.attempts").increment();
    }

    /**
     * 记录成功建立的连接，并更新当前活跃连接计数。
     */
    public void recordConnectionOpened() {
        if (activeConnections != null) {
            activeConnections.incrementAndGet();
        }
        meterRegistry.counter("stomp.clients.connected").increment();
    }

    /**
     * 记录连接关闭事件，并减少活跃连接计数。
     */
    public void recordConnectionClosed() {
        if (activeConnections != null) {
            activeConnections.decrementAndGet();
        }
        meterRegistry.counter("stomp.clients.disconnected").increment();
    }

    /**
     * 记录连接错误及原因标签，便于统计不同异常类别。
     *
     * @param reason 错误原因描述，null 或空值将归类为 unknown
     */
    public void recordConnectionError(String reason) {
        meterRegistry.counter("stomp.clients.connection.errors", "reason", reason == null ? "unknown" : reason)
            .increment();
    }

    /**
     * 记录收到的 STOMP 消息及其大小，用于流量和负载监控。
     *
     * @param command STOMP 命令名称
     * @param size 消息体大小（字节）
     */
    public void recordMessageReceived(String command, int size) {
        meterRegistry.counter("stomp.messages.received", "command", sanitize(command)).increment();
        meterRegistry.summary("stomp.messages.size", "command", sanitize(command)).record(size);
    }

    /**
     * 记录成功发送的 STOMP 消息数量。
     *
     * @param command STOMP 命令名称
     */
    public void recordMessageSent(String command) {
        meterRegistry.counter("stomp.messages.sent", "command", sanitize(command)).increment();
    }

    /**
     * 启动消息处理耗时计时器，返回的 Sample 需在处理结束时停止。
     *
     * @param command STOMP 命令名称
     * @return 计时样本对象
     */
    public Timer.Sample startMessageTimer(String command) {
        return Timer.start(meterRegistry);
    }

    /**
     * 停止消息处理计时，并将耗时记录到指标中。
     *
     * @param sample 先前启动的计时样本
     * @param command STOMP 命令名称
     */
    public void stopMessageTimer(Timer.Sample sample, String command) {
        Timer timer = commandTimers.computeIfAbsent(sanitize(command), key ->
            Timer.builder("stomp.messages.processing.time")
                .tag("command", key)
                .register(meterRegistry)
        );
        sample.stop(timer);
    }

    /**
     * 记录发生的协议错误数量。
     *
     * @param error STOMP 错误枚举
     */
    public void recordError(StompError error) {
        meterRegistry.counter("stomp.errors", "code", error.code()).increment();
    }

    private String sanitize(String value) {
        return value == null || value.isBlank() ? "unknown" : value;
    }
}

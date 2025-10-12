package cn.junlaile.msg.stream.relay.multi.support;

import jakarta.enterprise.context.ApplicationScoped;

import java.util.concurrent.atomic.AtomicLong;

/**
 * 提供轻量级缓存策略获取当前系统时间，既减少热点路径上的系统调用，又能在需要时保持高精度读取。
 * @author junlaile
 */
@ApplicationScoped
public class TimeProvider {

    private static final int DEFAULT_REFRESH_INTERVAL = 128;

    private final AtomicLong counter = new AtomicLong();
    private volatile long cachedTime;

    public TimeProvider() {
        this.cachedTime = System.currentTimeMillis();
    }

    /**
     * 返回当前纪元毫秒时间。该值会被缓存，并在调用次数达到 {@code DEFAULT_REFRESH_INTERVAL} 时刷新，
     * 以降低频繁调用 {@link System#currentTimeMillis()} 的开销。
     */
    public long currentTimeMillis() {
        long invocation = counter.incrementAndGet();
        if ((invocation & (DEFAULT_REFRESH_INTERVAL - 1)) == 0) {
            cachedTime = System.currentTimeMillis();
        }
        return cachedTime;
    }

    /**
     * 返回不经过缓存的当前纪元毫秒时间，适用于需要精确时间的场景。
     */
    public long highPrecisionTimeMillis() {
        cachedTime = System.currentTimeMillis();
        return cachedTime;
    }
}

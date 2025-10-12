package cn.junlaile.msg.stream.relay.multi.support;

import cn.junlaile.msg.stream.relay.multi.common.SystemConstants;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.inject.Inject;

import java.util.*;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicInteger;

@ApplicationScoped
public class ConnectionRateLimiter {

    private static final long WINDOW_MS = SystemConstants.RATE_LIMIT_WINDOW_MS;

    private final TimeProvider timeProvider;
    private final int maxConnections;
    private final int maxMessagesPerSession;
    private final int maxMessagesGlobal;

    private final AtomicInteger activeConnections = new AtomicInteger();
    private final AtomicInteger globalWindowCount = new AtomicInteger();
    private volatile long globalWindowStart;
    private final Map<String, SessionWindow> sessionWindows = new ConcurrentHashMap<>();

    @Inject
    public ConnectionRateLimiter(TimeProvider timeProvider) {
        this(timeProvider,
             SystemConstants.DEFAULT_MAX_CONNECTIONS,
             SystemConstants.DEFAULT_MAX_MESSAGES_PER_SESSION,
             SystemConstants.DEFAULT_MAX_MESSAGES_GLOBAL);
    }

    public ConnectionRateLimiter(TimeProvider timeProvider,
                                 int maxConnections,
                                 int maxMessagesPerSession,
                                 int maxMessagesGlobal) {
        this.timeProvider = timeProvider;
        this.maxConnections = maxConnections;
        this.maxMessagesPerSession = maxMessagesPerSession;
        this.maxMessagesGlobal = maxMessagesGlobal;
        this.globalWindowStart = timeProvider.currentTimeMillis();
    }

    public Decision tryOpenConnection(String sessionId) {
        if (activeConnections.get() >= maxConnections) {
            return Decision.createRejected("Maximum connection limit reached");
        }
        activeConnections.incrementAndGet();
        sessionWindows.put(sessionId, new SessionWindow(timeProvider.currentTimeMillis()));
        return Decision.createAllowed();
    }

    public void releaseConnection(String sessionId) {
        activeConnections.decrementAndGet();
        sessionWindows.remove(sessionId);
    }

    public boolean allowMessage(String sessionId) {
        long now = timeProvider.currentTimeMillis();
        refreshGlobalWindow(now);

        if (globalWindowCount.incrementAndGet() > maxMessagesGlobal) {
            return false;
        }

        SessionWindow window = sessionWindows.computeIfAbsent(sessionId,
            id -> new SessionWindow(now));
        if (window.increment(now, maxMessagesPerSession)) {
            return true;
        }
        return false;
    }

    private synchronized void refreshGlobalWindow(long now) {
        if (now - globalWindowStart >= WINDOW_MS) {
            globalWindowStart = now;
            globalWindowCount.set(0);
        }
    }

    private static final class SessionWindow {
        private long windowStart;
        private final AtomicInteger counter = new AtomicInteger();

        private SessionWindow(long windowStart) {
            this.windowStart = windowStart;
        }

        private boolean increment(long now, int limit) {
            if (now - windowStart >= WINDOW_MS) {
                windowStart = now;
                counter.set(0);
            }
            return counter.incrementAndGet() <= limit;
        }
    }

    public record Decision(boolean allowed, String reason) {
        public static Decision createAllowed() {
            return new Decision(true, null);
        }

        public static Decision createRejected(String reason) {
            return new Decision(false, reason);
        }
    }
}


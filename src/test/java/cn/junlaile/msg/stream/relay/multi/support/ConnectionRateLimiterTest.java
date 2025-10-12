package cn.junlaile.msg.stream.relay.multi.support;

import io.quarkus.test.junit.QuarkusTest;
import jakarta.inject.Inject;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

@QuarkusTest
class ConnectionRateLimiterTest {

    @Inject
    ConnectionRateLimiter rateLimiter;

    @Test
    void enforcePerSessionRateLimit() {
        String sessionId = "session-test";
        assertTrue(rateLimiter.tryOpenConnection(sessionId).allowed());

        boolean allowed = true;
        for (int i = 0; i < 150; i++) {
            allowed = rateLimiter.allowMessage(sessionId);
            if (!allowed) {
                break;
            }
        }

        assertFalse(allowed);
        rateLimiter.releaseConnection(sessionId);
    }
}


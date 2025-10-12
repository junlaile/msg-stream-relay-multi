package cn.junlaile.msg.stream.relay.multi.protocol.stomp;

import cn.junlaile.msg.stream.relay.multi.enums.StompVersion;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

class StompVersionTest {

    @Test
    void fromHeaderDefaultsToLatest() {
        assertEquals(StompVersion.V1_2, StompVersion.fromHeader(null));
        assertEquals(StompVersion.V1_2, StompVersion.fromHeader(""));
    }

    @Test
    void fromHeaderParsesKnownValues() {
        assertEquals(StompVersion.V1_0, StompVersion.fromHeader("1.0"));
        assertEquals(StompVersion.V1_1, StompVersion.fromHeader("1.1"));
        assertEquals(StompVersion.V1_2, StompVersion.fromHeader("1.2"));
    }
}


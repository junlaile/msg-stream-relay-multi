package cn.junlaile.msg.stream.relay.multi.protocol.common;

import cn.junlaile.msg.stream.relay.multi.protocol.stomp.StompFrame;
import org.junit.jupiter.api.Test;

import java.util.LinkedHashMap;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class MessageConverterPropertiesTest {

    @Test
    void extractMessagePropertiesParsesStandardHeaders() {
        Map<String, String> headers = new LinkedHashMap<>();
        headers.put("content-type", "application/json");
        headers.put("priority", "5");
        headers.put("persistent", "true");
        headers.put("expiration", "123");
        headers.put("message-id", "mid-1");
        headers.put("reply-to", "/queue/replies");
        headers.put("correlation-id", "cid-1");
        headers.put("timestamp", "456");
        headers.put("x-custom", "custom-value");

        StompFrame frame = new StompFrame("SEND", headers, "body");
        Map<String, Object> properties = MessageConverter.extractMessageProperties(frame);

        assertEquals("application/json", properties.get("contentType"));
        assertEquals(5, properties.get("priority"));
        assertEquals(2, properties.get("deliveryMode"));
        assertEquals(123L, properties.get("expiration"));
        assertEquals("mid-1", properties.get("messageId"));
        assertEquals("/queue/replies", properties.get("replyTo"));
        assertEquals("cid-1", properties.get("correlationId"));
        assertEquals(456L, properties.get("timestamp"));
        assertEquals("custom-value", properties.get("x-custom"));
    }

    @Test
    void extractMessagePropertiesIgnoresInvalidNumbers() {
        Map<String, String> headers = new LinkedHashMap<>();
        headers.put("priority", "not-a-number");
        headers.put("timestamp", "");

        StompFrame frame = new StompFrame("SEND", headers, "body");
        Map<String, Object> properties = MessageConverter.extractMessageProperties(frame);

        assertTrue(properties.isEmpty());
    }
}


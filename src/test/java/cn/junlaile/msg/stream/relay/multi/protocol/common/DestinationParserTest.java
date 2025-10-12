package cn.junlaile.msg.stream.relay.multi.protocol.common;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class DestinationParserTest {

    @Test
    void parseTopicDestination() {
        Destination destination = DestinationParser.parse("/topic/demo.news");
        assertNotNull(destination);
        assertTrue(destination.isTopic());
        assertEquals("amq.topic", destination.exchange());
        assertEquals("demo.news", destination.routingKey());
    }

    @Test
    void parseAmqQueueDestination() {
        Destination destination = DestinationParser.parse("/amq/queue/system.queue");
        assertNotNull(destination);
        assertTrue(destination.isQueue());
        assertEquals("system.queue", destination.queue());
    }

    @Test
    void parseTempQueueDestination() {
        Destination destination = DestinationParser.parse("/temp-queue/temp123");
        assertNotNull(destination);
        assertTrue(destination.isTempQueue());
        assertEquals("temp123", destination.queue());
    }
}


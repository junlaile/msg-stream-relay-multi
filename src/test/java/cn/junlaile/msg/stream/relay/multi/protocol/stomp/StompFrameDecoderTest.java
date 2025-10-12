package cn.junlaile.msg.stream.relay.multi.protocol.stomp;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class StompFrameDecoderTest {

    @Test
    void contentLengthMismatchThrowsException() {
        StompFrameDecoder decoder = new StompFrameDecoder();
        String frame = "SEND\ncontent-length:5\n\nabc\0";
        assertThrows(IllegalArgumentException.class, () -> decoder.append(frame));
    }

    @Test
    void validFrameDecodesSuccessfully() {
        StompFrameDecoder decoder = new StompFrameDecoder();
        String frame = "SEND\ncontent-length:4\nheader:value\n\nbody\0";
        List<StompFrame> frames = decoder.append(frame);
        assertEquals(1, frames.size());
        StompFrame stompFrame = frames.get(0);
        assertEquals("SEND", stompFrame.command());
        assertEquals("value", stompFrame.header("header"));
        assertEquals("body", stompFrame.body());
    }
}


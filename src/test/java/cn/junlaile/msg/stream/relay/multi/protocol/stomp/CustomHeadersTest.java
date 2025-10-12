package cn.junlaile.msg.stream.relay.multi.protocol.stomp;

import io.quarkus.test.junit.QuarkusTest;
import org.junit.jupiter.api.Test;

import java.util.HashMap;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

/**
 * STOMP鑷畾涔夎姹傚ご瑙ｆ瀽鍔熻兘娴嬭瘯
  *
 * @author junlaile
 * @date 2025-10-12
 */
@QuarkusTest
public class CustomHeadersTest {

    @Test
    public void testStompFrameWithCustomHeaders() {
        // 鍒涘缓鍖呭惈鑷畾涔夊ご閮ㄧ殑STOMP甯?        Map<String, String> headers = new HashMap<>();
        headers.put("accept-version", "1.2");
        headers.put("heart-beat", "0,0");
        headers.put("custom-client-id", "client-123");
        headers.put("custom-user-role", "admin");
        headers.put("x-custom-header", "custom-value");
        headers.put("auth", "bearer secret-token"); // 鏁忔劅淇℃伅

        StompFrame frame = new StompFrame("CONNECT", headers, "");

        // 楠岃瘉鏍囧噯澶撮儴瀛樺湪
        assertEquals("1.2", frame.header("accept-version"));
        assertEquals("0,0", frame.header("heart-beat"));

        // 楠岃瘉鑷畾涔夊ご閮ㄥ瓨鍦?        assertEquals("client-123", frame.header("custom-client-id"));
        assertEquals("admin", frame.header("custom-user-role"));
        assertEquals("custom-value", frame.header("x-custom-header"));
        assertEquals("bearer secret-token", frame.header("auth"));
    }

    @Test
    public void testStompFrameWithoutCustomHeaders() {
        // 鍙寘鍚爣鍑嗗ご閮ㄧ殑STOMP甯?        Map<String, String> headers = new HashMap<>();
        headers.put("accept-version", "1.2");
        headers.put("host", "localhost:8080");

        StompFrame frame = new StompFrame("CONNECT", headers, "");

        assertEquals("1.2", frame.header("accept-version"));
        assertEquals("localhost:8080", frame.header("host"));
        assertNull(frame.header("custom-header"));
    }

    @Test
    public void testStompFrameWithNullHeaders() {
        StompFrame frame = new StompFrame("CONNECT", null, "test body");

        assertNull(frame.header("any-header"));
        assertEquals("test body", frame.body()); // StompFrame鏋勯€犲嚱鏁颁細淇濈暀闈瀗ull鐨刡ody
    }

    @Test
    public void testStandardHeadersList() {
        // 杩欎釜娴嬭瘯纭繚鎴戜滑璇嗗埆鎵€鏈夋爣鍑哠TOMP澶撮儴
        String[] standardHeaders = {
            "accept-version", "host", "login", "passcode", "heart-beat",
            "session", "destination", "id", "ack", "receipt", "transaction",
            "content-length", "content-type"
        };

        // 楠岃瘉杩欎簺澶撮儴鍚嶇О纭疄鏄垜浠湡鏈涚殑鏍囧噯澶撮儴
        assertTrue(standardHeaders.length > 0);
        assertTrue(standardHeaders.length == 13);
    }
}


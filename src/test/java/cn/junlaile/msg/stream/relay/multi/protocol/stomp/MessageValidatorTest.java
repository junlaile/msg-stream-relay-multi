package cn.junlaile.msg.stream.relay.multi.protocol.stomp;

import io.quarkus.test.junit.QuarkusTest;
import jakarta.inject.Inject;
import org.junit.jupiter.api.Test;

import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

@QuarkusTest
class MessageValidatorTest {

    @Inject
    MessageValidator validator;

    @Test
    void validSendFramePassesValidation() {
        StompFrame frame = new StompFrame(
            "SEND",
            Map.of("destination", "/queue/demo", "content-type", "text/plain"),
            "payload"
        );

        MessageValidator.ValidationResult result = validator.validate(frame);
        assertTrue(result.valid());
    }

    @Test
    void missingDestinationFailsValidation() {
        StompFrame frame = new StompFrame("SEND", Map.of(), "payload");
        MessageValidator.ValidationResult result = validator.validate(frame);
        assertFalse(result.valid());
    }
}


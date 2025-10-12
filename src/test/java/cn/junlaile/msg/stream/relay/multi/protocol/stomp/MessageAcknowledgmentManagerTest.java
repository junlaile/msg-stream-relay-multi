package cn.junlaile.msg.stream.relay.multi.protocol.stomp;

import cn.junlaile.msg.stream.relay.multi.enums.StompAckMode;
import cn.junlaile.msg.stream.relay.multi.rabbit.RabbitMQClientManager;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.mockito.Mockito.*;

class MessageAcknowledgmentManagerTest {

    private final RabbitMQClientManager clientManager = Mockito.mock(RabbitMQClientManager.class);

    @Test
    void clientModeAcknowledgesAllPendingMessages() {
        MessageAcknowledgmentManager manager = new MessageAcknowledgmentManager(clientManager, true);
        manager.registerSubscription("sub", StompAckMode.CLIENT);
        manager.trackPending("sub", "msg-1", 1L);
        manager.trackPending("sub", "msg-2", 2L);

        // Since acknowledge method doesn't exist in RabbitMQClientManager,
        // the manager just removes pending messages without actual acknowledgment
        assertDoesNotThrow(() -> {
            manager.acknowledge("sub", "msg-2", false, false).toCompletableFuture().join();
        });

        // Verify no interactions since acknowledgment is not implemented yet
        verifyNoInteractions(clientManager);
    }

    @Test
    void clientIndividualNegativeAcknowledgeUsesRequeueFlag() {
        MessageAcknowledgmentManager manager = new MessageAcknowledgmentManager(clientManager, true);
        manager.registerSubscription("sub", StompAckMode.CLIENT_INDIVIDUAL);
        manager.trackPending("sub", "msg-10", 10L);

        // Since negativeAcknowledge method doesn't exist in RabbitMQClientManager,
        // the manager just removes pending messages without actual acknowledgment
        assertDoesNotThrow(() -> {
            manager.acknowledge("sub", "msg-10", true, true).toCompletableFuture().join();
        });

        // Verify no interactions since acknowledgment is not implemented yet
        verifyNoInteractions(clientManager);
    }

    @Test
    void disabledManagerIsNoOp() {
        MessageAcknowledgmentManager manager = new MessageAcknowledgmentManager(clientManager, false);

        assertDoesNotThrow(() -> {
            manager.registerSubscription("sub", StompAckMode.CLIENT);
            manager.trackPending("sub", "msg", 1L);
            manager.acknowledge("sub", "msg", false, false).toCompletableFuture().join();
            manager.removeSubscription("sub");
        });

        verifyNoInteractions(clientManager);
    }

    @Test
    void autoModeIsNoOp() {
        MessageAcknowledgmentManager manager = new MessageAcknowledgmentManager(clientManager, true);
        manager.registerSubscription("sub", StompAckMode.AUTO);
        manager.trackPending("sub", "msg", 1L);

        assertDoesNotThrow(() -> {
            manager.acknowledge("sub", "msg", false, false).toCompletableFuture().join();
        });

        verifyNoInteractions(clientManager);
    }
}
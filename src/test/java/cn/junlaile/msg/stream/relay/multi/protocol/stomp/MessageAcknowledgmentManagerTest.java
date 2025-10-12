package cn.junlaile.msg.stream.relay.multi.protocol.stomp;

import cn.junlaile.msg.stream.relay.multi.enums.StompAckMode;
import cn.junlaile.msg.stream.relay.multi.rabbit.RabbitMQClientManager;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;

import java.util.concurrent.CompletableFuture;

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

        when(clientManager.acknowledge(2L, true)).thenReturn(CompletableFuture.completedFuture(null));

        manager.acknowledge("sub", "msg-2", false, false).toCompletableFuture().join();

        verify(clientManager).acknowledge(2L, true);
        verifyNoMoreInteractions(clientManager);
    }

    @Test
    void clientIndividualNegativeAcknowledgeUsesRequeueFlag() {
        MessageAcknowledgmentManager manager = new MessageAcknowledgmentManager(clientManager, true);
        manager.registerSubscription("sub", StompAckMode.CLIENT_INDIVIDUAL);
        manager.trackPending("sub", "msg-10", 10L);

        when(clientManager.negativeAcknowledge(10L, false, true)).thenReturn(CompletableFuture.completedFuture(null));

        manager.acknowledge("sub", "msg-10", true, true).toCompletableFuture().join();

        verify(clientManager).negativeAcknowledge(10L, false, true);
        verifyNoMoreInteractions(clientManager);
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
}


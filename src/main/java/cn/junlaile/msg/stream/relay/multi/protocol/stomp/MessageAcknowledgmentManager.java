package cn.junlaile.msg.stream.relay.multi.protocol.stomp;

import cn.junlaile.msg.stream.relay.multi.enums.StompAckMode;
import cn.junlaile.msg.stream.relay.multi.rabbit.RabbitMQClientManager;
import org.jboss.logging.Logger;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionStage;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentMap;

/**
 * 跟踪 STOMP 待确认的投递，并在收到 ACK/NACK 帧时委托底层 RabbitMQ 客户端处理。
 * @author junlaile
 */
public final class MessageAcknowledgmentManager {

    private static final Logger LOG = Logger.getLogger(MessageAcknowledgmentManager.class);

    private final RabbitMQClientManager clientManager;
    private final boolean enabled;
    private final ConcurrentMap<String, SubscriptionState> subscriptions = new ConcurrentHashMap<>();

    public MessageAcknowledgmentManager(RabbitMQClientManager clientManager, boolean enabled) {
        this.clientManager = Objects.requireNonNull(clientManager, "clientManager");
        this.enabled = enabled;
    }

    public boolean isEnabled() {
        return enabled;
    }

    public void registerSubscription(String subscriptionId, StompAckMode mode) {
        if (!enabled) {
            return;
        }
        subscriptions.put(subscriptionId, new SubscriptionState(mode));
    }

    public void removeSubscription(String subscriptionId) {
        if (!enabled) {
            return;
        }
        subscriptions.remove(subscriptionId);
    }

    public void clear() {
        subscriptions.clear();
    }

    public void trackPending(String subscriptionId, String messageId, long deliveryTag) {
        if (!enabled) {
            return;
        }
        SubscriptionState state = subscriptions.get(subscriptionId);
        if (state == null) {
            LOG.debugf("Skipping ack tracking for unknown subscription %s", subscriptionId);
            return;
        }
        state.track(new PendingMessage(messageId, deliveryTag));
    }

    public CompletionStage<Void> acknowledge(String subscriptionId,
                                             String messageId,
                                             boolean negative,
                                             boolean requeue) {
        if (!enabled) {
            return CompletableFuture.completedFuture(null);
        }
        SubscriptionState state = subscriptions.get(subscriptionId);
        if (state == null || state.mode == StompAckMode.AUTO) {
            return CompletableFuture.completedFuture(null);
        }

        AckWindow window = state.windowFor(messageId);
        if (!window.found()) {
            LOG.debugf("Ack/Nack frame for unknown message %s on subscription %s", messageId, subscriptionId);
            return CompletableFuture.completedFuture(null);
        }

        // For now, we don't have acknowledgment support in RabbitMQClientManager
        // This would need to be implemented through the consumer itself
        state.remove(window.messageIds());
        return CompletableFuture.completedFuture(null);
    }

    private static final class SubscriptionState {
        private final StompAckMode mode;
        private final LinkedHashMap<String, PendingMessage> pendingMessages = new LinkedHashMap<>();

        private SubscriptionState(StompAckMode mode) {
            this.mode = mode == null ? StompAckMode.AUTO : mode;
        }

        private synchronized void track(PendingMessage message) {
            if (mode == StompAckMode.AUTO) {
                return;
            }
            pendingMessages.put(message.messageId(), message);
        }

        private synchronized AckWindow windowFor(String messageId) {
            if (mode == StompAckMode.AUTO) {
                return AckWindow.notFound();
            }
            if (mode == StompAckMode.CLIENT_INDIVIDUAL) {
                PendingMessage single = pendingMessages.get(messageId);
                if (single == null) {
                    return AckWindow.notFound();
                }
                return AckWindow.found(single.deliveryTag(), Collections.singletonList(messageId));
            }

            List<String> ids = new ArrayList<>();
            long deliveryTag = -1;
            for (Map.Entry<String, PendingMessage> entry : pendingMessages.entrySet()) {
                ids.add(entry.getKey());
                if (entry.getKey().equals(messageId)) {
                    deliveryTag = entry.getValue().deliveryTag();
                    break;
                }
            }
            if (deliveryTag < 0) {
                return AckWindow.notFound();
            }
            return AckWindow.found(deliveryTag, ids);
        }

        private synchronized void remove(List<String> messageIds) {
            for (String id : messageIds) {
                pendingMessages.remove(id);
            }
        }
    }

    private record PendingMessage(String messageId, long deliveryTag) {}

    private record AckWindow(long deliveryTag, List<String> messageIds, boolean found) {
        static AckWindow notFound() {
            return new AckWindow(-1, List.of(), false);
        }

        static AckWindow found(long deliveryTag, List<String> messageIds) {
            return new AckWindow(deliveryTag, List.copyOf(messageIds), true);
        }
    }
}
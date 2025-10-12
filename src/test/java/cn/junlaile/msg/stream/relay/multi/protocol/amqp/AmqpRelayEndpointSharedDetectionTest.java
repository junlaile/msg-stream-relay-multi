package cn.junlaile.msg.stream.relay.multi.protocol.amqp;

import cn.junlaile.msg.stream.relay.multi.config.AmqpRelayConfig;
import cn.junlaile.msg.stream.relay.multi.enums.AmqpSemanticMode;
import cn.junlaile.msg.stream.relay.multi.enums.SharedDetectionStrategy;
import cn.junlaile.msg.stream.relay.multi.rabbit.RabbitMQClientManager;
import cn.junlaile.msg.stream.relay.multi.support.QueueMappingManager;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import io.vertx.core.Vertx;
import org.apache.qpid.proton.amqp.Symbol;
import org.apache.qpid.proton.amqp.transport.Source;
import org.junit.jupiter.api.Test;

import java.lang.reflect.Method;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class AmqpRelayEndpointSharedDetectionTest {

    @Test
    void detectsSharedUsingDistributionMode() throws Exception {
        EndpointWithRegistry endpoint = newEndpoint(SharedDetectionStrategy.AUTO, true,
            List.of("shared:"),
            List.of("queue-shared", "shared"),
            List.of("copy"));

        org.apache.qpid.proton.amqp.messaging.Source source = new org.apache.qpid.proton.amqp.messaging.Source();
        source.setDistributionMode(Symbol.getSymbol("copy"));

        try {
            assertTrue(invokeIsShared(endpoint.endpoint(), source));
        } finally {
            endpoint.registry().close();
        }
    }

    @Test
    void detectsSharedUsingCapabilitiesSymbol() throws Exception {
        EndpointWithRegistry endpoint = newEndpoint(SharedDetectionStrategy.CAPABILITIES, true,
            List.of("shared:"),
            List.of("shared-subscription"),
            List.of());

        org.apache.qpid.proton.amqp.messaging.Source source = new org.apache.qpid.proton.amqp.messaging.Source();
        source.setCapabilities(Symbol.getSymbol("shared-subscription"));

        try {
            assertTrue(invokeIsShared(endpoint.endpoint(), source));
        } finally {
            endpoint.registry().close();
        }
    }

    @Test
    void fallsBackToAddressHintWhenCapabilitiesMissing() throws Exception {
        EndpointWithRegistry endpoint = newEndpoint(SharedDetectionStrategy.AUTO, true,
            List.of("shared:"),
            List.of(),
            List.of());

        org.apache.qpid.proton.amqp.messaging.Source source = new org.apache.qpid.proton.amqp.messaging.Source();
        source.setAddress("shared:/exchange/demo/demo");

        try {
            assertTrue(invokeIsShared(endpoint.endpoint(), source));
        } finally {
            endpoint.registry().close();
        }
    }

    @Test
    void returnsFalseWhenDetectionDisabled() throws Exception {
        EndpointWithRegistry endpoint = newEndpoint(SharedDetectionStrategy.AUTO, false,
            List.of("shared:"),
            List.of("shared"),
            List.of("copy"));

        org.apache.qpid.proton.amqp.messaging.Source source = new org.apache.qpid.proton.amqp.messaging.Source();
        source.setDistributionMode(Symbol.getSymbol("copy"));
        source.setCapabilities(Symbol.getSymbol("shared"));
        source.setAddress("shared:/exchange/demo/demo");

        try {
            assertFalse(invokeIsShared(endpoint.endpoint(), source));
        } finally {
            endpoint.registry().close();
        }
    }

    private boolean invokeIsShared(AmqpRelayEndpoint endpoint, Source source) throws Exception {
        Method method = AmqpRelayEndpoint.class.getDeclaredMethod("isShared", Source.class);
        method.setAccessible(true);
        return (boolean) method.invoke(endpoint, source);
    }

    private EndpointWithRegistry newEndpoint(SharedDetectionStrategy strategy,
                                             boolean enabled,
                                             List<String> hints,
                                             List<String> capabilitySymbols,
                                             List<String> distributionModes) {
        Vertx vertx = mock(Vertx.class);
        RabbitMQClientManager clientManager = mock(RabbitMQClientManager.class);
        QueueMappingManager queueMappingManager = mock(QueueMappingManager.class);
        when(queueMappingManager.getStats()).thenReturn(new QueueMappingManager.CacheStats(0, 0, 0, 0, 0));

        AmqpRelayConfig config = mock(AmqpRelayConfig.class);
        AmqpRelayConfig.EndpointConfig endpointConfig = mock(AmqpRelayConfig.EndpointConfig.class);
        when(endpointConfig.enabled()).thenReturn(true);
        when(endpointConfig.host()).thenReturn("localhost");
        when(endpointConfig.port()).thenReturn(5673);
        when(endpointConfig.idleTimeoutSeconds()).thenReturn(60);
        when(endpointConfig.initialCredits()).thenReturn(50);
        when(config.endpoint()).thenReturn(endpointConfig);
        when(config.semanticMode()).thenReturn(AmqpSemanticMode.LEGACY);
        when(config.dynamicQueuePrefix()).thenReturn("queue-");
        when(config.dynamicQueueDurable()).thenReturn(false);
        when(config.dynamicQueueExclusive()).thenReturn(false);
        when(config.dynamicQueueAutoDelete()).thenReturn(true);
        when(config.dynamicQueueIdleTtlSeconds()).thenReturn(1800);
        when(config.sharedQueuePrefix()).thenReturn("shared");
        when(config.sharedQueueDurable()).thenReturn(false);
        when(config.autoDeleteShared()).thenReturn(true);
        when(config.sharedIdleTtlSeconds()).thenReturn(60);
        when(config.flowMinCreditThreshold()).thenReturn(5);
        when(config.flowResumeCreditThreshold()).thenReturn(20);
        when(config.flowBufferSize()).thenReturn(1000);
        when(config.flowBufferOverflowPolicy()).thenReturn("drop-oldest");

        AmqpRelayConfig.SharedDetectionConfig detectionConfig = mock(AmqpRelayConfig.SharedDetectionConfig.class);
        when(detectionConfig.enabled()).thenReturn(enabled);
        when(detectionConfig.strategy()).thenReturn(strategy);
        when(detectionConfig.addressHints()).thenReturn(hints);
        when(detectionConfig.capabilitySymbols()).thenReturn(capabilitySymbols);
        when(detectionConfig.distributionModes()).thenReturn(distributionModes);
        when(config.sharedDetection()).thenReturn(detectionConfig);

        SimpleMeterRegistry meterRegistry = new SimpleMeterRegistry();
        AmqpRelayEndpoint endpoint = new AmqpRelayEndpoint(vertx, clientManager, queueMappingManager, config, meterRegistry);
        return new EndpointWithRegistry(endpoint, meterRegistry);
    }

    private record EndpointWithRegistry(AmqpRelayEndpoint endpoint,
                                        SimpleMeterRegistry registry) {
    }
}


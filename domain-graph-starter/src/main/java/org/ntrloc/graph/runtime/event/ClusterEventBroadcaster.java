/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package org.ntrloc.graph.runtime.event;

import com.hazelcast.topic.ITopic;
import jakarta.annotation.PreDestroy;
import org.ntrloc.graph.runtime.cluster.ClusterService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.event.ContextClosedEvent;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Component;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

import java.time.Duration;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.function.Predicate;

/**
 * The one mechanism for app-wide change signals to connected UIs: on a Hazelcast ITopic, so every publish reaches
 * clients on every node, never just this one. A live tap, not a buffered queue (see SseEmitterRegistry).
 */
@Component
public class ClusterEventBroadcaster {

    private static final Logger LOG = LoggerFactory.getLogger(ClusterEventBroadcaster.class);
    private static final String EVENTS_TOPIC = "ntrloc.events";

    /** Under the usual 60-second idle timeout of proxies and load balancers: one shared heartbeat for every client. */
    private static final Duration HEARTBEAT_INTERVAL = Duration.ofSeconds(30);

    private final ITopic<ClusterEvent> topic;
    private final SseEmitterRegistry<ClusterEvent> registry =
            new SseEmitterRegistry<>(event -> SseEmitter.event().name(event.type()).data(event.payload()));
    private final ScheduledExecutorService heartbeatExecutor =
            Executors.newSingleThreadScheduledExecutor(r -> {
                Thread t = new Thread(r, "cluster-event-heartbeat");
                t.setDaemon(true);
                return t;
            });

    /**
     * Subscribes to the cluster's events topic, relaying each event to this node's connected clients.
     *
     * @param clusterService provides the topic
     */
    public ClusterEventBroadcaster(ClusterService clusterService) {
        this.topic = clusterService.getTopic(EVENTS_TOPIC);
        topic.addMessageListener(message -> {
            ClusterEvent event = message.getMessageObject();
            int delivered = registry.publish(event);
            LOG.info("Delivered {} event to {} of {} connected clients", event.type(), delivered, registry.size());
        });
        heartbeatExecutor.scheduleAtFixedRate(() -> registry.broadcastComment("heartbeat"),
                HEARTBEAT_INTERVAL.toSeconds(), HEARTBEAT_INTERVAL.toSeconds(), TimeUnit.SECONDS);
    }

    /**
     * Sends an event to every node's connected clients.
     *
     * @param type what changed
     * @param payload what goes with it
     */
    public void publish(String type, String payload) {
        topic.publish(new ClusterEvent(type, payload));
    }

    /**
     * Connects a client to this node's events.
     *
     * @param filter which events the client gets
     * @return the client's stream
     */
    public SseEmitter register(Predicate<ClusterEvent> filter) {
        return registry.register(filter);
    }

    @EventListener(ContextClosedEvent.class)
    void closeStreams() {
        registry.completeAll();
    }

    @PreDestroy
    void shutdown() {
        heartbeatExecutor.shutdownNow();
    }
}

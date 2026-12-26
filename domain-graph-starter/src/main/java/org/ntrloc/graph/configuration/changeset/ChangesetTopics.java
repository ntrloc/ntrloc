/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package org.ntrloc.graph.configuration.changeset;

import com.hazelcast.topic.ITopic;
import org.ntrloc.graph.runtime.cluster.ClusterService;
import org.springframework.stereotype.Component;

import java.util.function.Consumer;

/**
 * The only way changeset code reaches the cluster: every topic it gets is named under "changeset.", so changeset code
 * can't listen to, or publish on, a live topic. ArchitectureRulesTest keeps the rest of the changeset package off
 * ClusterService and Hazelcast, and live code out of the "changeset." names.
 */
@Component
public class ChangesetTopics {

    /** The prefix every changeset topic's name has. */
    public static final String PREFIX = "changeset.";

    private final ClusterService clusterService;

    /**
     * Creates the topics.
     *
     * @param clusterService provides the topics
     */
    public ChangesetTopics(ClusterService clusterService) {
        this.clusterService = clusterService;
    }

    /**
     * A changeset topic; {@code fromOtherNodes} hears what other nodes publish on it, never this node's own messages.
     *
     * @param <T> the message type
     * @param name the topic's name, under the prefix
     * @param fromOtherNodes hears other nodes' messages
     * @return the topic
     */
    public <T> ChangesetTopic<T> topic(String name, Consumer<T> fromOtherNodes) {
        ITopic<T> topic = clusterService.getTopic(PREFIX + name);
        topic.addMessageListener(message -> {
            if (!message.getPublishingMember().equals(clusterService.getLocalMember())) {
                fromOtherNodes.accept(message.getMessageObject());
            }
        });
        return new ChangesetTopic<>(topic);
    }

    /**
     * A changeset topic.
     *
     * @param <T> the message type
     */
    public static final class ChangesetTopic<T> {

        private final ITopic<T> topic;

        private ChangesetTopic(ITopic<T> topic) {
            this.topic = topic;
        }

        /**
         * Publishes a message to every node.
         *
         * @param message the message
         */
        public void publish(T message) {
            topic.publish(message);
        }
    }
}

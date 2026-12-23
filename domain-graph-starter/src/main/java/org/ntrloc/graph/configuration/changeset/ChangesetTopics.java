/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package org.ntrloc.graph.configuration.changeset;

import com.hazelcast.topic.ITopic;
import org.ntrloc.graph.runtime.cluster.ClusterService;
import org.springframework.stereotype.Component;

import java.util.function.Consumer;

// The only way changeset code reaches the cluster (notes §13.1): every topic it gets is named under "changeset.",
// so changeset code can't listen to, or publish on, a live topic. ArchitectureRulesTest keeps the rest of the
// changeset package off ClusterService and Hazelcast, and live code out of the "changeset." names.
@Component
public class ChangesetTopics {

    public static final String PREFIX = "changeset.";

    private final ClusterService clusterService;

    public ChangesetTopics(ClusterService clusterService) {
        this.clusterService = clusterService;
    }

    /** A changeset topic; `fromOtherNodes` hears what other nodes publish on it, never this node's own messages. */
    public <T> ChangesetTopic<T> topic(String name, Consumer<T> fromOtherNodes) {
        ITopic<T> topic = clusterService.getTopic(PREFIX + name);
        topic.addMessageListener(message -> {
            if (!message.getPublishingMember().equals(clusterService.getLocalMember())) {
                fromOtherNodes.accept(message.getMessageObject());
            }
        });
        return new ChangesetTopic<>(topic);
    }

    public static final class ChangesetTopic<T> {

        private final ITopic<T> topic;

        private ChangesetTopic(ITopic<T> topic) {
            this.topic = topic;
        }

        public void publish(T message) {
            topic.publish(message);
        }
    }
}

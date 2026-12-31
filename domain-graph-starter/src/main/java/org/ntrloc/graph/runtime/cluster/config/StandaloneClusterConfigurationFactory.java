/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package org.ntrloc.graph.runtime.cluster.config;

import com.hazelcast.config.Config;
import com.hazelcast.config.ListConfig;
import com.hazelcast.config.MapConfig;
import com.hazelcast.config.QueueConfig;
import com.hazelcast.config.ScheduledExecutorConfig;
import com.hazelcast.config.TopicConfig;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
import org.ntrloc.graph.runtime.cluster.ClusterConfigurationFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;

import java.util.List;

/** A cluster of one: joins no other members. */
@Component
@ConditionalOnProperty(value = "cluster.strategy", havingValue = "standalone", matchIfMissing = true)
public class StandaloneClusterConfigurationFactory extends AbstractClusterConfiguration implements ClusterConfigurationFactory {

    private static final Logger LOG = LogManager.getLogger(StandaloneClusterConfigurationFactory.class);

    /**
     * Creates the factory.
     *
     * @param clusterName the cluster's name
     * @param mapConfigs the cluster's maps
     * @param listConfigs the cluster's lists
     * @param topicConfigs the cluster's topics
     * @param queueConfigs the cluster's queues
     * @param scheduledExecutorConfigs the cluster's scheduled executors
     */
    public StandaloneClusterConfigurationFactory(@Value("#{systemIdentity.clusterName()}") String clusterName,
                                                 List<MapConfig> mapConfigs,
                                                 List<ListConfig> listConfigs,
                                                 List<TopicConfig> topicConfigs,
                                                 List<QueueConfig> queueConfigs,
                                                 List<ScheduledExecutorConfig> scheduledExecutorConfigs) {
        super(clusterName, mapConfigs, listConfigs, topicConfigs, queueConfigs, scheduledExecutorConfigs);
    }

    @Override
    public Config getObject() {
        LOG.info("Enabling standalone clustering");
        Config cfg = getBaseConfiguration();
        return cfg;
    }

}

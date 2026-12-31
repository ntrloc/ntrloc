/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package org.ntrloc.graph.runtime.cluster.config;

import com.hazelcast.config.AwsConfig;
import com.hazelcast.config.Config;
import com.hazelcast.config.JoinConfig;
import com.hazelcast.config.ListConfig;
import com.hazelcast.config.MapConfig;
import com.hazelcast.config.NetworkConfig;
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

/** Finds cluster members through AWS discovery. */
@Component
@ConditionalOnProperty(value = "cluster.strategy", havingValue = "aws")
public class AwsClusterConfigurationFactory extends AbstractClusterConfiguration implements ClusterConfigurationFactory {

    private static final Logger LOG = LogManager.getLogger(AwsClusterConfigurationFactory.class);

    @Value("${cluster.aws.iamRole}")
    private String iamRole;

    @Value("${cluster.aws.tagName}")
    private String tagName;

    @Value("${cluster.aws.tagValue}")
    private String tagValue;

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
    public AwsClusterConfigurationFactory(@Value("#{systemIdentity.clusterName()}") String clusterName,
                                          List<MapConfig> mapConfigs,
                                          List<ListConfig> listConfigs,
                                          List<TopicConfig> topicConfigs,
                                          List<QueueConfig> queueConfigs,
                                          List<ScheduledExecutorConfig> scheduledExecutorConfigs) {
        super(clusterName, mapConfigs, listConfigs, topicConfigs, queueConfigs, scheduledExecutorConfigs);
    }

    @Override
    public Config getObject() {
        LOG.info("Enabling AWS clustering");
        Config cfg = getBaseConfiguration();

        NetworkConfig network = cfg.getNetworkConfig();
        JoinConfig joinConfig = network.getJoin();
        AwsConfig awsConfig = joinConfig.getAwsConfig();
        awsConfig.setEnabled(true);
        awsConfig.setProperty("iam-role", iamRole);
        awsConfig.setProperty("tag-key", tagName);
        awsConfig.setProperty("tag-value", tagValue);

        return cfg;
    }

}

/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package org.ntrloc.graph.runtime.cluster;

import com.hazelcast.config.Config;
import org.springframework.beans.factory.FactoryBean;

/** Builds the Hazelcast configuration for one way of finding cluster members. */
public interface ClusterConfigurationFactory extends FactoryBean<Config> {

    default Class<?> getObjectType() {
        return Config.class;
    }

    default boolean isSingleton() {
        return true;
    }

}

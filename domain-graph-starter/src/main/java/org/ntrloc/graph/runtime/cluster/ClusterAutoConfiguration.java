/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package org.ntrloc.graph.runtime.cluster;

import org.springframework.context.annotation.ComponentScan;
import org.springframework.context.annotation.Configuration;

/** Picks up the cluster's beans. */
@Configuration
@ComponentScan("org.ntrloc.graph.runtime.cluster")
public class ClusterAutoConfiguration {

    /** Creates the configuration. */
    public ClusterAutoConfiguration() {
        // Constructor required by doclint for Javadoc purposes.
    }
}

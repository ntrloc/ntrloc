/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package org.ntrloc.graph.runtime.startup;

/**
 * Which system this is and which environment it runs in: spring.application.name and graph.environment, both required.
 * Everything else that names the system is made from them (the cluster name, telemetry's service and environment), so
 * they can't disagree.
 *
 * @param name the system's name, as people know it
 * @param environment where it runs: dev, qa, staging, prod…
 */
public record SystemIdentity(String name, String environment) {

    /**
     * The name nodes of one cluster share: the system's in this environment, so another environment's nodes never join.
     *
     * @return the cluster's name
     */
    public String clusterName() {
        return name + "-" + environment;
    }
}

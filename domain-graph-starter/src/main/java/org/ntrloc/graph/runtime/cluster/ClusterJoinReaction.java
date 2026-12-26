/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package org.ntrloc.graph.runtime.cluster;

/** Something to do once this node has joined the cluster. */
@FunctionalInterface
public interface ClusterJoinReaction {

    /** Called once this node has joined the cluster. */
    void clusterJoined();

}

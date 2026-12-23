/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package org.ntrloc.graph.runtime.cluster;

import com.hazelcast.cluster.Member;
import com.hazelcast.core.HazelcastInstance;
import com.hazelcast.map.IMap;
import com.hazelcast.topic.ITopic;

import java.util.Set;

public interface ClusterService {

    /**
     * Returns true if this node is the leader node in the cluster.
     */
    boolean isLeaderNode();

    boolean isJoined();

    Set<Member> getClusterMembers();

    Member getLocalMember();

    void addClusterJoinReaction(ClusterJoinReaction reaction);

    <K, V> IMap<K, V> getMap(String name);

    <T> ITopic<T> getTopic(String name);

    /**
     * The underlying Hazelcast member, for libraries that integrate with Hazelcast directly
     * (Spring Session). This service still owns its lifecycle.
     */
    HazelcastInstance getHazelcastInstance();

}

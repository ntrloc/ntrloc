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

/** This node's view of the cluster: its members, and the shared maps and topics. */
public interface ClusterService {

    /**
     * Returns true if this node is the leader node in the cluster.
     *
     * @return whether this node leads
     */
    boolean isLeaderNode();

    /**
     * Whether this node has joined the cluster.
     *
     * @return whether it has
     */
    boolean isJoined();

    /**
     * The cluster's members.
     *
     * @return the members, this node included
     */
    Set<Member> getClusterMembers();

    /**
     * This node, as a member.
     *
     * @return the member
     */
    Member getLocalMember();

    /**
     * Adds something to do once this node has joined; done at once if it already has.
     *
     * @param reaction what to do
     */
    void addClusterJoinReaction(ClusterJoinReaction reaction);

    /**
     * A map shared across the cluster.
     *
     * @param <K> the key type
     * @param <V> the value type
     * @param name the map's name
     * @return the map
     */
    <K, V> IMap<K, V> getMap(String name);

    /**
     * A topic shared across the cluster.
     *
     * @param <T> the message type
     * @param name the topic's name
     * @return the topic
     */
    <T> ITopic<T> getTopic(String name);

    /**
     * The underlying Hazelcast member, for libraries that integrate with Hazelcast directly
     * (Spring Session). This service still owns its lifecycle.
     *
     * @return the member
     */
    HazelcastInstance getHazelcastInstance();

}

/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package org.ntrloc.graph.security.identity.user;

import org.springframework.context.event.EventListener;
import org.ntrloc.graph.runtime.event.DatabaseReplacedEvent;
import com.hazelcast.topic.ITopic;
import org.ntrloc.graph.runtime.cluster.ClusterService;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicLong;

/**
 * Who each user is now: name, email, groups and admin flag, or that they no longer exist. Filled as users are asked
 * for; cleared on every node when users, groups or memberships change.
 */
@Component
public class UserAccessCache {

    /**
     * A user as they are now.
     *
     * @param displayName their display name
     * @param email their email
     * @param groupIds the groups they're in
     * @param isAdmin whether they're an admin
     */
    public record UserAccess(String displayName, String email, Set<UUID> groupIds, boolean isAdmin) {}

    private static final String TOPIC_NAME = "usersChanged";

    private final JdbcClient jdbcClient;
    private final ClusterService clusterService;
    private final ITopic<String> topic;
    /** A user who no longer exists is remembered too, as a Lookup with null access. */
    private final Map<UUID, Lookup> users = new ConcurrentHashMap<>();
    /** Bumped on every clear: a load that began before a clear isn't kept, since it may hold what the clear was for. */
    private final AtomicLong generation = new AtomicLong();

    /**
     * Creates the cache, cleared whenever any node says users changed.
     *
     * @param jdbcClient reads users
     * @param clusterService carries the change messages
     */
    public UserAccessCache(JdbcClient jdbcClient, ClusterService clusterService) {
        this.jdbcClient = jdbcClient;
        this.clusterService = clusterService;
        this.topic = clusterService.getTopic(TOPIC_NAME);
        topic.addMessageListener(message -> {
            if (!message.getPublishingMember().equals(clusterService.getLocalMember())) clear();
        });
    }

    /**
     * The user as they are now; empty if they no longer exist.
     *
     * @param userId the user
     * @return the user, or empty
     */
    public Optional<UserAccess> of(UUID userId) {
        Lookup cached = users.get(userId);
        if (cached != null) return Optional.ofNullable(cached.access());
        long loadedAt = generation.get();
        Optional<UserAccess> loaded = load(userId);
        if (generation.get() == loadedAt) users.putIfAbsent(userId, new Lookup(loaded.orElse(null)));
        return loaded;
    }

    /**
     * Moves on whenever this node learns that users, groups or memberships changed. Something built from them when it
     * stood lower is out of date.
     *
     * @return the generation
     */
    public long generation() {
        return generation.get();
    }

    /** Users, groups or memberships changed: clear once the caller's transaction commits, here and on every node. */
    public void changed() {
        if (!TransactionSynchronizationManager.isSynchronizationActive()) {
            clearEverywhere();
            return;
        }
        if (TransactionSynchronizationManager.hasResource(this)) return;
        TransactionSynchronizationManager.bindResource(this, Boolean.TRUE);
        TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
            @Override
            public void afterCompletion(int status) {
                TransactionSynchronizationManager.unbindResource(UserAccessCache.this);
                if (status == STATUS_COMMITTED) clearEverywhere();
            }
        });
    }

    private void clearEverywhere() {
        clear();
        topic.publish(UUID.randomUUID().toString());
    }

    /** Only this node's: whoever replaced the database tells each node. */
    @EventListener(DatabaseReplacedEvent.class)
    void onDatabaseReplaced() {
        clear();
    }

    private void clear() {
        generation.incrementAndGet();
        users.clear();
    }

    private record UserRecord(String displayName, String email, boolean isAdmin) {}

    private Optional<UserAccess> load(UUID userId) {
        return jdbcClient.sql("SELECT display_name, email, is_admin FROM security_user WHERE id = :userId")
                .param("userId", userId)
                .query((rs, _) -> new UserRecord(rs.getString("display_name"), rs.getString("email"), rs.getBoolean("is_admin")))
                .optional()
                .map(u -> new UserAccess(u.displayName(), u.email(), groupsOf(userId), u.isAdmin()));
    }

    /** The user's groups and every group above them (as UserGroupStore.getUserGroupIdsForUser). */
    private Set<UUID> groupsOf(UUID userId) {
        return Set.copyOf(jdbcClient.sql("""
                WITH RECURSIVE effective_groups(group_id) AS (
                    SELECT group_id FROM security_user_group_member WHERE user_id = :userId
                    UNION
                    SELECT g.parent_id FROM security_user_group g JOIN effective_groups eg ON g.id = eg.group_id
                    WHERE g.parent_id IS NOT NULL
                )
                SELECT group_id FROM effective_groups
                """).param("userId", userId).query(UUID.class).list());
    }

    private record Lookup(UserAccess access) {
    }
}

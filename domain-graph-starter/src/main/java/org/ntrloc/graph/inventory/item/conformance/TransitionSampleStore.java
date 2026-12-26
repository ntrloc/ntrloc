/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package org.ntrloc.graph.inventory.item.conformance;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

import java.time.LocalDate;
import java.util.HashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

/**  Daily counts per open transition and the item type or link type it reaches. UTC days. */
@Repository
public class TransitionSampleStore {

    private static final String REMAINING = "remaining";

    /**
     * A transition and a scope it reaches.
     *
     * @param transitionId the transition
     * @param scopeId the item type or link type
     */
    public record Key(UUID transitionId, UUID scopeId) {}

    /**
     * One day's count.
     *
     * @param day the day
     * @param remaining how many stood in the way
     */
    public record Sample(LocalDate day, long remaining) {}

    /**
     * A transition and scope's newest count.
     *
     * @param key the transition and scope
     * @param remaining how many stood in the way
     */
    public record Latest(Key key, long remaining) {}

    private static final String TODAY = "(now() AT TIME ZONE 'UTC')::date";
    private static final String TRANSITION = "transition";
    private static final String SCOPE = "scope";

    private final JdbcClient jdbcClient;

    /**
     * Creates the store.
     *
     * @param jdbcClient runs the SQL
     */
    public TransitionSampleStore(JdbcClient jdbcClient) {
        this.jdbcClient = jdbcClient;
    }

    /**
     * Today, by the database's clock in UTC.
     *
     * @return the date
     */
    public LocalDate today() {
        return jdbcClient.sql("SELECT " + TODAY).query(LocalDate.class).single();
    }

    /**
     * The transitions and scopes counted today.
     *
     * @return the keys
     */
    public Set<Key> sampledToday() {
        return new HashSet<>(jdbcClient.sql("SELECT transition_id, scope_id FROM transition_sample WHERE sampled_on = " + TODAY)
                .query((rs, _) -> key(rs)).list());
    }

    /**
     * Today's count; a node that got there first keeps its own.
     *
     * @param key the transition and scope
     * @param remaining how many stand in the way
     */
    public void sample(Key key, long remaining) {
        jdbcClient.sql("""
                        INSERT INTO transition_sample (transition_id, scope_id, sampled_on, remaining) VALUES (:transition, :scope, %s, :remaining)
                        ON CONFLICT DO NOTHING
                        """.formatted(TODAY))
                .param(TRANSITION, key.transitionId()).param(SCOPE, key.scopeId()).param(REMAINING, remaining).update();
    }

    /**
     * The samples from {@code since} on, oldest first.
     *
     * @param key the transition and scope
     * @param since the first day
     * @return the samples
     */
    public List<Sample> since(Key key, LocalDate since) {
        return jdbcClient.sql("""
                        SELECT sampled_on, remaining FROM transition_sample
                        WHERE transition_id = :transition AND scope_id = :scope AND sampled_on >= :since ORDER BY sampled_on
                        """)
                .param(TRANSITION, key.transitionId()).param(SCOPE, key.scopeId()).param("since", since)
                .query((rs, _) -> sample(rs)).list();
    }

    /**
     * The newest sample on or before {@code day}.
     *
     * @param key the transition and scope
     * @param day the day
     * @return the sample, or empty
     */
    public Optional<Sample> onOrBefore(Key key, LocalDate day) {
        return jdbcClient.sql("""
                        SELECT sampled_on, remaining FROM transition_sample
                        WHERE transition_id = :transition AND scope_id = :scope AND sampled_on <= :day ORDER BY sampled_on DESC LIMIT 1
                        """)
                .param(TRANSITION, key.transitionId()).param(SCOPE, key.scopeId()).param("day", day)
                .query((rs, _) -> sample(rs)).optional();
    }

    /**
     * Each transition and scope's newest count.
     *
     * @return the counts
     */
    public List<Latest> latest() {
        return jdbcClient.sql("""
                        SELECT DISTINCT ON (transition_id, scope_id) transition_id, scope_id, remaining FROM transition_sample
                        ORDER BY transition_id, scope_id, sampled_on DESC
                        """)
                .query((rs, _) -> new Latest(key(rs), rs.getLong(REMAINING))).list();
    }

    private static Key key(java.sql.ResultSet rs) throws java.sql.SQLException {
        return new Key(rs.getObject("transition_id", UUID.class), rs.getObject("scope_id", UUID.class));
    }

    private static Sample sample(java.sql.ResultSet rs) throws java.sql.SQLException {
        return new Sample(rs.getObject("sampled_on", LocalDate.class), rs.getLong(REMAINING));
    }
}

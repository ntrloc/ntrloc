/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package org.ntrloc.graph.configuration.changelog;

import org.ntrloc.graph.runtime.cluster.ClusterService;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.util.Optional;

/**
 * Prunes the live changelog to the retention set on the Operations screen (none set: keeps everything), hourly, on the
 * leader. Never removes what an open draft may still need: the one live-side job that reads drafts, and it can only
 * keep too much.
 */
@Component
public class ChangeLogRetention {

    static final String RETENTION_DAYS = "changelog.retention-days";

    private final JdbcClient jdbcClient;
    private final ClusterService clusterService;

    /**
     * Creates the retention.
     *
     * @param jdbcClient runs the SQL
     * @param clusterService prunes on the leader only
     */
    public ChangeLogRetention(JdbcClient jdbcClient, ClusterService clusterService) {
        this.jdbcClient = jdbcClient;
        this.clusterService = clusterService;
    }

    /**
     * Days to keep entries; empty: keep everything.
     *
     * @return the days, or empty
     */
    public Optional<Integer> retentionDays() {
        return jdbcClient.sql("SELECT value FROM operations_setting WHERE name = :name").param("name", RETENTION_DAYS)
                .query(String.class).optional().map(Integer::valueOf);
    }

    /**
     * {@code days} null keeps everything.
     *
     * @param days the days to keep entries
     */
    public void setRetentionDays(Integer days) {
        if (days == null) {
            jdbcClient.sql("DELETE FROM operations_setting WHERE name = :name").param("name", RETENTION_DAYS).update();
            return;
        }
        if (days < 1) throw new IllegalArgumentException("Retention is at least one day");
        jdbcClient.sql("""
                INSERT INTO operations_setting (name, value) VALUES (:name, :value)
                ON CONFLICT (name) DO UPDATE SET value = EXCLUDED.value
                """).param("name", RETENTION_DAYS).param("value", days.toString()).update();
    }

    @Scheduled(fixedDelayString = "PT1H", initialDelayString = "PT5M")
    void pruneOnLeader() {
        if (clusterService.isLeaderNode()) prune();
    }

    /**
     * How many entries the log holds, and when the oldest was made (null when it's empty).
     *
     * @param entries how many
     * @param oldest when the oldest was made
     */
    public record Size(long entries, java.time.OffsetDateTime oldest) {}

    /**
     * How many entries the log holds, and when the oldest was made.
     *
     * @return the size
     */
    public Size size() {
        return jdbcClient.sql("SELECT COUNT(*) AS entries, MIN(at) AS oldest FROM config_change_log")
                .query((rs, _) -> new Size(rs.getLong("entries"), rs.getObject("oldest", java.time.OffsetDateTime.class)))
                .single();
    }

    /**
     * Removes entries older than the retention period that no open changeset needs; returns how many.
     *
     * @return how many were removed
     */
    public int prune() {
        return retentionDays().map(days -> jdbcClient.sql("""
                DELETE FROM config_change_log
                WHERE at < now() - make_interval(days => :days)
                  AND seq <= COALESCE((SELECT MIN(changelog_position) FROM changeset WHERE status = 'OPEN'), 9223372036854775807)
                """).param("days", days).update()).orElse(0);
    }
}

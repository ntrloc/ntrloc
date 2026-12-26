/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package org.ntrloc.graph.configuration.schema.revision;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

/**
 * Schema revisions: UTC milliseconds, one per applied batch of schema changes. The database's clock is the one that
 * counts, so nodes' clocks can't disagree.
 */
@Component
public class SchemaRevisionStore {

    /** Any key works, as long as only schema batches take it. */
    private static final long LOCK_KEY = 0x5C4E3A_0001L;

    private final JdbcClient jdbcClient;

    /**
     * Creates the store.
     *
     * @param jdbcClient runs the SQL
     */
    public SchemaRevisionStore(JdbcClient jdbcClient) {
        this.jdbcClient = jdbcClient;
    }

    /** Holds the schema for one batch of changes until the caller's transaction ends: batches go one at a time. */
    public void lock() {
        jdbcClient.sql("SELECT pg_advisory_xact_lock(:key)").param("key", LOCK_KEY).query((rs, _) -> 0).single();
    }

    /**
     * The schema revision now.
     *
     * @return the revision
     */
    public long current() {
        return jdbcClient.sql("SELECT MAX(revision) FROM schema_revision").query(Long.class).single();
    }

    /**
     * Makes the next revision: now, or a millisecond past the last if now isn't later. Call holding the lock.
     *
     * @return the revision
     */
    public long next() {
        return jdbcClient.sql("""
                INSERT INTO schema_revision (revision)
                SELECT GREATEST((extract(epoch FROM clock_timestamp()) * 1000)::bigint, MAX(revision) + 1) FROM schema_revision
                RETURNING revision
                """).query(Long.class).single();
    }
}

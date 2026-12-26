/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package org.ntrloc.graph.configuration.peering;

import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.Optional;
import java.util.UUID;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.lang.Nullable;

/**
 * Peering taken down on purpose, here, stored so every node answers alike (PeeringMaintenanceFilter) and a restart
 * keeps it.
 */
public class PeeringMaintenanceStore {

    /**
     * This domain's maintenance notice, told to peers in place of an answer.
     *
     * @param until until when it is down, if known
     * @param note why, for peers
     * @param since when it was set
     * @param setBy who set it
     */
    public record Notice(@Nullable Instant until, @Nullable String note, Instant since, @Nullable String setBy) {
    }

    private static final String UNTIL = "until";

    private final JdbcClient jdbc;

    /**
     * Creates the store.
     *
     * @param jdbc runs the SQL
     */
    public PeeringMaintenanceStore(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    /**
     * The notice in force, if any.
     *
     * @return the notice, or empty
     */
    public Optional<Notice> current() {
        return jdbc.sql("""
                SELECT m.until, m.note, m.since, u.display_name FROM peering_maintenance m LEFT JOIN security_user u ON u.id = m.set_by
                """).query((rs, row) -> {
            OffsetDateTime until = rs.getObject(UNTIL, OffsetDateTime.class);
            return new Notice(until == null ? null : until.toInstant(), rs.getString("note"), rs.getObject("since", OffsetDateTime.class).toInstant(),
                    rs.getString("display_name"));
        }).optional();
    }

    void begin(@Nullable Instant until, @Nullable String note, UUID by) {
        jdbc.sql("""
                INSERT INTO peering_maintenance (only_one, until, note, since, set_by) VALUES (true, :until, :note, now(), :by)
                ON CONFLICT (only_one) DO UPDATE SET until = EXCLUDED.until, note = EXCLUDED.note, set_by = EXCLUDED.set_by
                """).param(UNTIL, until == null ? null : OffsetDateTime.ofInstant(until, ZoneOffset.UTC))
                .param("note", note == null || note.isBlank() ? null : note.strip()).param("by", by).update();
    }

    void end() {
        jdbc.sql("DELETE FROM peering_maintenance").update();
    }
}

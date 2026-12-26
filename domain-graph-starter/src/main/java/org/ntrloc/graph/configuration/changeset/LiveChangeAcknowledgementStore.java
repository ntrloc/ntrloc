/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package org.ntrloc.graph.configuration.changeset;

import org.ntrloc.graph.configuration.changelog.ChangeEntries;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

import java.util.List;
import java.util.UUID;

/**
 * What a changeset has to hear about from live: live's changelog entries since the changeset started, the latest per
 * element, less what it has acknowledged. Reads live's log (changesets read live, never the reverse); acknowledgements
 * are the changeset's own (changeset_notice_ack). Written only by ChangesetService.
 */
@Component
public class LiveChangeAcknowledgementStore {

    private static final String PARAM_CHANGESET_ID = "changesetId";

    private final JdbcClient jdbcClient;

    /**
     * Creates the store.
     *
     * @param jdbcClient runs the SQL
     */
    public LiveChangeAcknowledgementStore(JdbcClient jdbcClient) {
        this.jdbcClient = jdbcClient;
    }

    /**
     * The live changes a changeset has yet to acknowledge, the latest per element.
     *
     * @param changesetId the changeset
     * @param since the live changelog position it started at
     * @return the changes
     */
    public List<LiveChange> open(UUID changesetId, long since) {
        return jdbcClient.sql("SELECT DISTINCT ON (l.element_key) " + ChangeEntries.ENTRY_COLUMNS + ","
                        + " COUNT(*) OVER (PARTITION BY l.element_key) AS changes"
                        + " FROM config_change_log l"
                        + " LEFT JOIN changeset_notice_ack a ON a.changeset_id = :changesetId AND a.element_key = l.element_key"
                        + " WHERE l.seq > :since AND (a.seq IS NULL OR l.seq > a.seq)"
                        + " ORDER BY l.element_key, l.seq DESC")
                .param(PARAM_CHANGESET_ID, changesetId).param("since", since)
                .query((rs, _) -> new LiveChange(ChangeEntries.entry(rs), rs.getInt("changes")))
                .list().stream()
                .sorted((a, b) -> Long.compare(a.latest().seq(), b.latest().seq()))
                .toList();
    }

    /**
     * Acknowledges the element's changes up to {@code seq}; a later change opens it again.
     *
     * @param changesetId the changeset
     * @param elementKey the element
     * @param seq the latest entry acknowledged
     * @param by who acknowledged it
     */
    public void acknowledge(UUID changesetId, String elementKey, long seq, UUID by) {
        jdbcClient.sql("""
                INSERT INTO changeset_notice_ack (changeset_id, element_key, seq, acked_by) VALUES (:changesetId, :elementKey, :seq, :by)
                ON CONFLICT (changeset_id, element_key) DO UPDATE SET seq = GREATEST(changeset_notice_ack.seq, EXCLUDED.seq),
                    acked_by = EXCLUDED.acked_by, acked_at = now()
                """).param(PARAM_CHANGESET_ID, changesetId).param("elementKey", elementKey).param("seq", seq).param("by", by).update();
    }

    /**
     * Copies a changeset's acknowledgements into another (a clone).
     *
     * @param from the original
     * @param to the clone
     */
    public void copy(UUID from, UUID to) {
        jdbcClient.sql("""
                INSERT INTO changeset_notice_ack (changeset_id, element_key, seq, acked_by, acked_at)
                SELECT :to, element_key, seq, acked_by, acked_at FROM changeset_notice_ack WHERE changeset_id = :from
                """).param("from", from).param("to", to).update();
    }
}

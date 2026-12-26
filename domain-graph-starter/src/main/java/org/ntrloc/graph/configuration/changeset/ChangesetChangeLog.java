/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package org.ntrloc.graph.configuration.changeset;

import org.ntrloc.graph.configuration.changelog.ChangeEntries;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Each changeset's changelog (changeset_change_log): who changed what in the changeset, and when -- its grant changes,
 * reconciliations, participants, and its start and close. The same entries as live's ChangeLog, in a table of their
 * own, written only by changeset code.
 */
@Component
public class ChangesetChangeLog extends ChangeEntries {

    /**
     * Creates the log.
     *
     * @param jdbcClient runs the SQL
     */
    public ChangesetChangeLog(JdbcClient jdbcClient) {
        super(jdbcClient, "changeset_change_log", "changeset_id");
    }

    @Override
    public void append(UUID changesetId, String kind, String elementKey, Collection<UUID> refs, Map<String, ?> before, Map<String, ?> after) {
        super.append(changesetId, kind, elementKey, refs, before, after);
    }

    /**
     * The changeset's entries, oldest first.
     *
     * @param changesetId the changeset
     * @return the entries
     */
    public List<Entry> entries(UUID changesetId) {
        return entriesIn(changesetId);
    }
}

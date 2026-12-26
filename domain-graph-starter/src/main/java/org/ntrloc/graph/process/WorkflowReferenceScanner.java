/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package org.ntrloc.graph.process;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.List;

/**
 * Whether a process key is still named in the schema or grants: the "not in use" check before a process is deleted,
 * since nothing in the database keeps such a reference valid.
 */
@Component
public class WorkflowReferenceScanner {

    private static final String COL_MACHINE = "machine";
    private static final String IN_STATE_MACHINE = "\" in state machine \"";

    private final JdbcClient jdbcClient;

    WorkflowReferenceScanner(JdbcClient jdbcClient) {
        this.jdbcClient = jdbcClient;
    }

    /**
     * Human-readable descriptions of everything currently referencing this process id. Empty means "safe to delete".
     *
     * @param processId the process's id
     * @return the descriptions; empty when nothing refers to it
     */
    public List<String> processReferences(String processId) {
        List<String> refs = new ArrayList<>();
        jdbcClient.sql("""
                SELECT sm.name AS machine, s.name AS state,
                       CASE WHEN s.entry_process_id = :key THEN 'entry' ELSE 'exit' END AS role
                FROM schema_state s
                JOIN schema_state_machine sm ON sm.id = s.state_machine_id
                WHERE (s.entry_process_id = :key OR s.exit_process_id = :key) AND s.removal_id IS NULL
                """)
                .param("key", processId)
                .query((rs, _) -> "state \"" + rs.getString("state") + IN_STATE_MACHINE
                        + rs.getString(COL_MACHINE) + "\" (" + rs.getString("role") + " process)")
                .list().forEach(refs::add);
        jdbcClient.sql("""
                SELECT sm.name AS machine, t.name AS transition
                FROM schema_state_transition t
                JOIN schema_state fs ON fs.id = t.from_state_id
                JOIN schema_state_machine sm ON sm.id = fs.state_machine_id
                WHERE t.process_id = :key AND t.removal_id IS NULL
                """)
                .param("key", processId)
                .query((rs, _) -> "transition \"" + rs.getString("transition") + IN_STATE_MACHINE
                        + rs.getString(COL_MACHINE) + "\"")
                .list().forEach(refs::add);
        return refs;
    }
}

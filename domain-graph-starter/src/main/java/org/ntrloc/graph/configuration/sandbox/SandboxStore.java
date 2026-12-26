/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package org.ntrloc.graph.configuration.sandbox;

import org.ntrloc.graph.configuration.sandbox.SandboxRecord.Status;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.lang.Nullable;
import org.springframework.stereotype.Component;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/**
 * The sandbox registry's storage: sandboxes and their participants (tables sandbox, sandbox_participant). Written only
 * by SandboxService.
 */
@Component
public class SandboxStore implements SandboxStoreWriter {

    private static final String PARAM_CHANGESET_ID = "changesetId";

    private static final String COLUMNS = "s.id, s.name, s.changeset_id, s.status, s.created_by, s.created_at, s.closed_by, s.closed_at";
    private static final String SELECT = "SELECT " + COLUMNS + " FROM sandbox s ";
    private static final String PARAM_SANDBOX_ID = "sandboxId";
    private static final String PARAM_USER_ID = "userId";

    private final JdbcClient jdbcClient;

    /**
     * Creates the store.
     *
     * @param jdbcClient runs the SQL
     */
    public SandboxStore(JdbcClient jdbcClient) {
        this.jdbcClient = jdbcClient;
    }

    @Override
    public SandboxRecord create(String name, @Nullable UUID changesetId, UUID createdBy) {
        return jdbcClient.sql("INSERT INTO sandbox (name, changeset_id, created_by) VALUES (:name, :changesetId, :createdBy) RETURNING "
                        + COLUMNS.replace("s.", ""))
                .param("name", name).param(PARAM_CHANGESET_ID, changesetId).param("createdBy", createdBy)
                .query((rs, _) -> row(rs)).single();
    }

    @Override
    public Optional<SandboxRecord> find(UUID id) {
        return jdbcClient.sql(SELECT + "WHERE s.id = :id").param("id", id).query((rs, _) -> row(rs)).optional();
    }

    @Override
    public List<SandboxRecord> listOpen() {
        return jdbcClient.sql(SELECT + "WHERE s.status = 'OPEN' ORDER BY s.created_at").query((rs, _) -> row(rs)).list();
    }

    @Override
    public List<SandboxRecord> listOpenFor(UUID userId) {
        return jdbcClient.sql("""
                SELECT %s FROM sandbox s JOIN sandbox_participant p ON p.sandbox_id = s.id
                WHERE s.status = 'OPEN' AND p.user_id = :userId ORDER BY s.created_at
                """.formatted(COLUMNS))
                .param(PARAM_USER_ID, userId).query((rs, _) -> row(rs)).list();
    }

    @Override
    public List<SandboxParticipantRecord> participants(UUID sandboxId) {
        return jdbcClient.sql("""
                SELECT u.id, u.display_name, u.email, p.added_at FROM sandbox_participant p
                JOIN security_user u ON u.id = p.user_id WHERE p.sandbox_id = :sandboxId ORDER BY u.display_name
                """)
                .param(PARAM_SANDBOX_ID, sandboxId)
                .query((rs, _) -> new SandboxParticipantRecord(rs.getObject("id", UUID.class), rs.getString("display_name"),
                        rs.getString("email"), rs.getObject("added_at", OffsetDateTime.class)))
                .list();
    }

    @Override
    public boolean isParticipant(UUID sandboxId, UUID userId) {
        return jdbcClient.sql("SELECT EXISTS (SELECT 1 FROM sandbox_participant WHERE sandbox_id = :sandboxId AND user_id = :userId)")
                .param(PARAM_SANDBOX_ID, sandboxId).param(PARAM_USER_ID, userId).query(Boolean.class).single();
    }

    @Override
    public Optional<SandboxRecord> findOpenShowing(UUID changesetId) {
        return jdbcClient.sql(SELECT + "WHERE s.changeset_id = :changesetId AND s.status = 'OPEN'").param(PARAM_CHANGESET_ID, changesetId)
                .query((rs, _) -> row(rs)).optional();
    }

    @Override
    public Optional<SandboxRecord> attach(UUID sandboxId, UUID changesetId) {
        return jdbcClient.sql("UPDATE sandbox SET changeset_id = :changesetId WHERE id = :sandboxId AND status = 'OPEN' RETURNING "
                        + COLUMNS.replace("s.", ""))
                .param(PARAM_SANDBOX_ID, sandboxId).param(PARAM_CHANGESET_ID, changesetId).query((rs, _) -> row(rs)).optional();
    }

    @Override
    public void addParticipant(UUID sandboxId, UUID userId) {
        jdbcClient.sql("INSERT INTO sandbox_participant (sandbox_id, user_id) VALUES (:sandboxId, :userId) ON CONFLICT DO NOTHING")
                .param(PARAM_SANDBOX_ID, sandboxId).param(PARAM_USER_ID, userId).update();
    }

    @Override
    public void removeParticipant(UUID sandboxId, UUID userId) {
        jdbcClient.sql("DELETE FROM sandbox_participant WHERE sandbox_id = :sandboxId AND user_id = :userId")
                .param(PARAM_SANDBOX_ID, sandboxId).param(PARAM_USER_ID, userId).update();
    }

    @Override
    public Optional<SandboxRecord> close(UUID sandboxId, UUID closedBy) {
        return jdbcClient.sql("""
                UPDATE sandbox SET status = 'CLOSED', closed_by = :closedBy, closed_at = now()
                WHERE id = :sandboxId AND status = 'OPEN' RETURNING %s
                """.formatted(COLUMNS.replace("s.", "")))
                .param(PARAM_SANDBOX_ID, sandboxId).param("closedBy", closedBy).query((rs, _) -> row(rs)).optional();
    }

    private static SandboxRecord row(java.sql.ResultSet rs) throws java.sql.SQLException {
        return new SandboxRecord(rs.getObject("id", UUID.class), rs.getString("name"), rs.getObject("changeset_id", UUID.class),
                Status.valueOf(rs.getString("status")), rs.getObject("created_by", UUID.class), rs.getObject("created_at", OffsetDateTime.class),
                rs.getObject("closed_by", UUID.class), rs.getObject("closed_at", OffsetDateTime.class));
    }
}

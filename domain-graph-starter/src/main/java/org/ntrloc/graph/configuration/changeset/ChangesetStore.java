/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package org.ntrloc.graph.configuration.changeset;

import org.ntrloc.graph.configuration.changeset.ChangesetRecord.Status;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/** The changeset registry's storage (table changeset). Written only by ChangesetService. */
@Component
public class ChangesetStore implements ChangesetStoreWriter {

    private static final String PARAM_CHANGESET_ID = "changesetId";

    private static final String COLUMNS = "id, name, status, created_by, created_at, closed_by, closed_at, changelog_position, revision";
    private static final String SELECT = "SELECT " + COLUMNS + " FROM changeset ";

    private final JdbcClient jdbcClient;

    /**
     * Creates the store.
     *
     * @param jdbcClient runs the SQL
     */
    public ChangesetStore(JdbcClient jdbcClient) {
        this.jdbcClient = jdbcClient;
    }

    @Override
    public ChangesetRecord create(String name, UUID createdBy, long changelogPosition) {
        return jdbcClient.sql("INSERT INTO changeset (name, created_by, changelog_position) VALUES (:name, :createdBy, :position) RETURNING " + COLUMNS)
                .param("name", name).param("createdBy", createdBy).param("position", changelogPosition)
                .query((rs, _) -> row(rs)).single();
    }

    @Override
    public Optional<ChangesetRecord> find(UUID id) {
        return jdbcClient.sql(SELECT + "WHERE id = :id").param("id", id).query((rs, _) -> row(rs)).optional();
    }

    @Override
    public List<ChangesetRecord> listOpen() {
        return jdbcClient.sql(SELECT + "WHERE status = 'OPEN' ORDER BY created_at").query((rs, _) -> row(rs)).list();
    }

    @Override
    @Transactional(propagation = Propagation.MANDATORY)
    public Optional<ChangesetRecord> lockOpen(UUID id) {
        return jdbcClient.sql(SELECT + "WHERE id = :id AND status = 'OPEN' FOR UPDATE").param("id", id).query((rs, _) -> row(rs)).optional();
    }

    @Override
    public Optional<ChangesetRecord> close(UUID id, Status status, UUID closedBy) {
        return jdbcClient.sql("""
                UPDATE changeset SET status = :status, closed_by = :closedBy, closed_at = now()
                WHERE id = :id AND status = 'OPEN' RETURNING %s
                """.formatted(COLUMNS))
                .param("id", id).param("status", status.name()).param("closedBy", closedBy)
                .query((rs, _) -> row(rs)).optional();
    }

    @Override
    public java.util.OptionalLong bumpRevision(UUID id) {
        return jdbcClient.sql("UPDATE changeset SET revision = revision + 1 WHERE id = :id AND status = 'OPEN' RETURNING revision")
                .param("id", id).query(Long.class).optional()
                .map(java.util.OptionalLong::of).orElse(java.util.OptionalLong.empty());
    }

    @Override
    public java.util.OptionalLong elementVersion(UUID changesetId, String elementKey) {
        return jdbcClient.sql("SELECT version FROM changeset_element WHERE changeset_id = :changesetId AND element_key = :key")
                .param(PARAM_CHANGESET_ID, changesetId).param("key", elementKey).query(Long.class).optional()
                .map(java.util.OptionalLong::of).orElse(java.util.OptionalLong.empty());
    }

    @Override
    public long bumpElementVersion(UUID changesetId, String elementKey) {
        return jdbcClient.sql("""
                INSERT INTO changeset_element (changeset_id, element_key, version) VALUES (:changesetId, :key, 1)
                ON CONFLICT (changeset_id, element_key) DO UPDATE SET version = changeset_element.version + 1 RETURNING version
                """)
                .param(PARAM_CHANGESET_ID, changesetId).param("key", elementKey).query(Long.class).single();
    }

    @Override
    public java.util.Map<String, Long> elementVersions(UUID changesetId) {
        java.util.Map<String, Long> versions = new java.util.LinkedHashMap<>();
        jdbcClient.sql("SELECT element_key, version FROM changeset_element WHERE changeset_id = :changesetId ORDER BY element_key")
                .param(PARAM_CHANGESET_ID, changesetId)
                .query((org.springframework.jdbc.core.RowCallbackHandler) rs -> versions.put(rs.getString("element_key"), rs.getLong("version")));
        return versions;
    }

    @Override
    public void putElementVersion(UUID changesetId, String elementKey, long version) {
        jdbcClient.sql("INSERT INTO changeset_element (changeset_id, element_key, version) VALUES (:changesetId, :key, :version)")
                .param(PARAM_CHANGESET_ID, changesetId).param("key", elementKey).param("version", version).update();
    }

    private static ChangesetRecord row(java.sql.ResultSet rs) throws java.sql.SQLException {
        return new ChangesetRecord(rs.getObject("id", UUID.class), rs.getString("name"), Status.valueOf(rs.getString("status")),
                rs.getObject("created_by", UUID.class), rs.getObject("created_at", OffsetDateTime.class),
                rs.getObject("closed_by", UUID.class), rs.getObject("closed_at", OffsetDateTime.class), rs.getLong("changelog_position"),
                rs.getLong("revision"));
    }
}

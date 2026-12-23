/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package org.ntrloc.graph.configuration.schema.type;

import org.ntrloc.graph.configuration.changelog.ChangeEntries;
import org.ntrloc.graph.security.identity.principal.NtrlocPrincipal;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.OffsetDateTime;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Removal and restore entries for schema elements (table schema_element_status; docs/ntrloc-schema-evolution-plan.md
 * decisions 44, 47): appended, never changed or pruned. Written only by SchemaHistory.
 */
@Component
public class SchemaElementStatusStore {

    public enum Status { REMOVED, RESTORED }

    public record Entry(long seq, String kind, UUID elementId, Status status, UUID removalId, OffsetDateTime at, UUID actorId,
                        String actorName, long schemaRevision) {}

    private final JdbcClient jdbcClient;

    public SchemaElementStatusStore(JdbcClient jdbcClient) {
        this.jdbcClient = jdbcClient;
    }

    public void append(String kind, UUID elementId, Status status, UUID removalId, long schemaRevision) {
        NtrlocPrincipal actor = ChangeEntries.currentActor();
        jdbcClient.sql("""
                INSERT INTO schema_element_status (kind, element_id, status, removal_id, actor_id, actor_name, schema_revision)
                VALUES (:kind, :elementId, :status, :removalId, :actorId, :actorName, :schemaRevision)
                """)
                .param("kind", kind).param("elementId", elementId).param("status", status.name()).param("removalId", removalId)
                .param("actorId", actor == null ? null : actor.id()).param("actorName", actor == null ? null : actor.displayName())
                .param("schemaRevision", schemaRevision)
                .update();
    }

    /** Each removal's entry (one of its elements'), by removal id. */
    public Map<UUID, Entry> removals() {
        Map<UUID, Entry> removals = new HashMap<>();
        jdbcClient.sql("""
                SELECT DISTINCT ON (removal_id) seq, kind, element_id, status, removal_id, at, actor_id, actor_name, schema_revision
                FROM schema_element_status WHERE status = 'REMOVED' ORDER BY removal_id, seq
                """).query(SchemaElementStatusStore::entry).list().forEach(e -> removals.put(e.removalId(), e));
        return removals;
    }

    /** The element's entries, oldest first. */
    public List<Entry> history(UUID elementId) {
        return jdbcClient.sql("""
                SELECT seq, kind, element_id, status, removal_id, at, actor_id, actor_name, schema_revision
                FROM schema_element_status WHERE element_id = :elementId ORDER BY seq
                """)
                .param("elementId", elementId)
                .query(SchemaElementStatusStore::entry)
                .list();
    }

    private static Entry entry(ResultSet rs, int row) throws SQLException {
        return new Entry(rs.getLong("seq"), rs.getString("kind"), rs.getObject("element_id", UUID.class),
                Status.valueOf(rs.getString("status")), rs.getObject("removal_id", UUID.class), rs.getObject("at", OffsetDateTime.class),
                rs.getObject("actor_id", UUID.class), rs.getString("actor_name"), rs.getLong("schema_revision"));
    }
}

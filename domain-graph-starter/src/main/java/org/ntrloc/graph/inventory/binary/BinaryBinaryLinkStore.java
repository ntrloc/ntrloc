/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package org.ntrloc.graph.inventory.binary;

import org.ntrloc.graph.configuration.schema.binarytype.BinaryLinkTables;
import org.springframework.boot.sql.init.dependency.DependsOnDatabaseInitialization;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.ObjectMapper;

import java.time.OffsetDateTime;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

// The binary link register (register_binary_binary_link, its ends, and each link type's property table), as item links are
// stored: one record per link, one end record per binary with the perspective it sees the link through.
@Component
@DependsOnDatabaseInitialization
class BinaryBinaryLinkStore implements BinaryBinaryLinkStoreReader, BinaryBinaryLinkStoreWriter, BinaryLinkTables {

    private static final String PARAM_BINARY_ID = "binaryId";
    private static final String PARAM_PERSPECTIVE_ID = "perspectiveId";

    private final JdbcClient jdbcClient;
    private final ObjectMapper objectMapper;

    BinaryBinaryLinkStore(JdbcClient jdbcClient, ObjectMapper objectMapper) {
        this.jdbcClient = jdbcClient;
        this.objectMapper = objectMapper;
    }

    /** Named by the link type's id, as item link tables are. */
    static String linkTableName(UUID linkTypeId) {
        return "register_binary_binary_link_" + linkTypeId.toString().replace("-", "");
    }

    @Override
    public void ensureTableFor(UUID linkTypeId) {
        jdbcClient.sql("""
                CREATE TABLE IF NOT EXISTS %s (
                    register_binary_link_id UUID PRIMARY KEY REFERENCES register_binary_binary_link(id) ON DELETE CASCADE,
                    properties              JSONB NOT NULL
                )
                """.formatted(linkTableName(linkTypeId))).update();
    }

    @Override
    public UUID insert(UUID linkTypeId, List<End> ends, Map<UUID, Object> properties) {
        UUID id = jdbcClient.sql("INSERT INTO register_binary_binary_link (link_definition_id) VALUES (:linkTypeId) RETURNING id")
                .param("linkTypeId", linkTypeId)
                .query(UUID.class).single();
        for (End end : ends) {
            jdbcClient.sql("""
                    INSERT INTO register_binary_binary_link_perspective (register_binary_link_id, perspective_id, register_binary_id)
                    VALUES (:linkId, :perspectiveId, :binaryId)
                    """)
                    .param("linkId", id).param(PARAM_PERSPECTIVE_ID, end.perspectiveId()).param(PARAM_BINARY_ID, end.binaryId())
                    .update();
        }
        Map<String, Object> json = new LinkedHashMap<>();
        properties.forEach((propertyId, value) -> json.put(propertyId.toString(), value));
        jdbcClient.sql("INSERT INTO %s (register_binary_link_id, properties) VALUES (:linkId, :properties::jsonb)"
                        .formatted(linkTableName(linkTypeId)))
                .param("linkId", id).param("properties", objectMapper.writeValueAsString(json))
                .update();
        return id;
    }

    @Override
    public boolean delete(UUID linkId) {
        return jdbcClient.sql("DELETE FROM register_binary_binary_link WHERE id = :id").param("id", linkId).update() > 0;
    }

    @Override
    public void deleteLinks(UUID binaryId, UUID perspectiveId) {
        jdbcClient.sql("""
                DELETE FROM register_binary_binary_link WHERE id IN (
                    SELECT register_binary_link_id FROM register_binary_binary_link_perspective
                    WHERE register_binary_id = :binaryId AND perspective_id = :perspectiveId)
                """)
                .param(PARAM_BINARY_ID, binaryId).param(PARAM_PERSPECTIVE_ID, perspectiveId)
                .update();
    }

    @Override
    public java.util.Set<UUID> reachable(UUID rootId) {
        return new java.util.HashSet<>(jdbcClient.sql("""
                        WITH RECURSIVE reached(id) AS (
                            SELECT CAST(:rootId AS uuid)
                            UNION
                            SELECT other.register_binary_id
                            FROM reached r
                            JOIN register_binary_binary_link_perspective mine ON mine.register_binary_id = r.id
                            JOIN register_binary_binary_link_perspective other
                              ON other.register_binary_link_id = mine.register_binary_link_id AND other.id <> mine.id
                            JOIN register_binary b ON b.id = other.register_binary_id
                            WHERE b.made_from IS NOT NULL
                        )
                        SELECT id FROM reached WHERE id <> :rootId
                        """)
                .param("rootId", rootId)
                .query(UUID.class)
                .list());
    }

    @Override
    public List<StoredLink> links(UUID binaryId, UUID perspectiveId, UUID linkTypeId) {
        return jdbcClient.sql("""
                        SELECT rbl.id, other.register_binary_id AS other_id, lt.properties::text AS properties, rbl.created_at
                        FROM register_binary_binary_link_perspective mine
                        JOIN register_binary_binary_link rbl ON rbl.id = mine.register_binary_link_id
                        JOIN register_binary_binary_link_perspective other ON other.register_binary_link_id = rbl.id AND other.id <> mine.id
                        JOIN %s lt ON lt.register_binary_link_id = rbl.id
                        WHERE mine.register_binary_id = :binaryId AND mine.perspective_id = :perspectiveId
                        ORDER BY rbl.id
                        """.formatted(linkTableName(linkTypeId)))
                .param(PARAM_BINARY_ID, binaryId).param(PARAM_PERSPECTIVE_ID, perspectiveId)
                .query((rs, _) -> new StoredLink(rs.getObject("id", UUID.class), rs.getObject("other_id", UUID.class),
                        properties(rs.getString("properties")), rs.getObject("created_at", OffsetDateTime.class).toInstant()))
                .list();
    }

    @Override
    public int count(UUID binaryId, UUID perspectiveId) {
        return jdbcClient.sql("""
                        SELECT count(*) FROM register_binary_binary_link_perspective
                        WHERE register_binary_id = :binaryId AND perspective_id = :perspectiveId
                        """)
                .param(PARAM_BINARY_ID, binaryId).param(PARAM_PERSPECTIVE_ID, perspectiveId)
                .query(Integer.class).single();
    }

    private Map<UUID, Object> properties(String json) {
        Map<String, Object> byKey = objectMapper.readValue(json, new TypeReference<Map<String, Object>>() {});
        Map<UUID, Object> byId = new LinkedHashMap<>();
        byKey.forEach((key, value) -> byId.put(UUID.fromString(key), value));
        return byId;
    }
}

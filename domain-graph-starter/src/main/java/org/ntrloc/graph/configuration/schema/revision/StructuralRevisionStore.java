/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package org.ntrloc.graph.configuration.schema.revision;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;
import tools.jackson.databind.ObjectMapper;

import java.util.HashMap;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

/** Item types', traits' and link types' structural revisions (table schema_structural_revision). Written only by StructuralRevisions. */
@Component
public class StructuralRevisionStore {

    private static final String REVISION = "revision";
    private static final String COL_PROPERTIES = "properties";
    private static final String SCHEMA_REVISION = "schemaRevision";

    /**
     * One of an item type's or trait's revisions (the latest, where a method says so).
     *
     * @param revision the revision
     * @param definitions its definitions
     */
    public record Latest(int revision, StructuralDefinitions definitions) {}

    private static final String OWNER = "owner";

    /**
     * A revision's copy as it judges items: without the properties removed after it was written (the
     * stored copy keeps them, as history), unless the removal took its owner too. A property restored on its own comes
     * back as added: to the latest revision, or a new one, never to copies written before its removal.
     */
    private static final String PROPERTIES = """
            jsonb_set(r.properties, '{properties}', COALESCE((
                    SELECT jsonb_agg(p.value ORDER BY p.ordinality)
                    FROM jsonb_array_elements(r.properties -> 'properties') WITH ORDINALITY p
                    WHERE NOT EXISTS (SELECT 1 FROM schema_element_status s
                        WHERE s.element_id = (p.value ->> 'id')::uuid AND s.status = 'REMOVED' AND s.schema_revision > r.schema_revision
                        AND NOT EXISTS (SELECT 1 FROM schema_element_status o
                            WHERE o.element_id = COALESCE(r.item_type_id, r.trait_id, r.link_type_id) AND o.removal_id = s.removal_id))),
                '[]'::jsonb))::text AS properties""";

    private final JdbcClient jdbcClient;
    private final ObjectMapper objectMapper;

    /**
     * Creates the store.
     *
     * @param jdbcClient runs the SQL
     * @param objectMapper writes and reads the definitions
     */
    public StructuralRevisionStore(JdbcClient jdbcClient, ObjectMapper objectMapper) {
        this.jdbcClient = jdbcClient;
        this.objectMapper = objectMapper;
    }

    /**
     * Each item type's and trait's latest revision, by its id.
     *
     * @return the revisions, by owner id
     */
    public Map<UUID, Latest> latest() {
        Map<UUID, Latest> latest = new HashMap<>();
        jdbcClient.sql("""
                SELECT DISTINCT ON (COALESCE(item_type_id, trait_id, link_type_id)) COALESCE(item_type_id, trait_id, link_type_id) AS owner, revision, %s
                FROM schema_structural_revision r ORDER BY COALESCE(item_type_id, trait_id, link_type_id), revision DESC
                """.formatted(PROPERTIES))
                .query((org.springframework.jdbc.core.RowCallbackHandler) rs -> latest.put(rs.getObject(OWNER, UUID.class),
                        new Latest(rs.getInt(REVISION), objectMapper.readValue(rs.getString(COL_PROPERTIES), StructuralDefinitions.class))));
        return latest;
    }

    /**
     * An item type's or trait's latest revision.
     *
     * @param ownerId the item type or trait
     * @return the revision, or empty if it has none
     */
    public Optional<Latest> latest(UUID ownerId) {
        return jdbcClient.sql("""
                SELECT revision, %s FROM schema_structural_revision r
                WHERE COALESCE(item_type_id, trait_id, link_type_id) = :owner ORDER BY revision DESC LIMIT 1
                """.formatted(PROPERTIES)).param(OWNER, ownerId)
                .query((rs, _) -> new Latest(rs.getInt(REVISION), objectMapper.readValue(rs.getString(COL_PROPERTIES), StructuralDefinitions.class)))
                .optional();
    }

    /**
     * An item type's or trait's revisions from {@code revision} on, oldest first.
     *
     * @param ownerId the item type or trait
     * @param revision the first revision
     * @return the revisions
     */
    public java.util.List<Latest> from(UUID ownerId, int revision) {
        return jdbcClient.sql("""
                SELECT revision, %s FROM schema_structural_revision r
                WHERE COALESCE(item_type_id, trait_id, link_type_id) = :owner AND revision >= :revision ORDER BY revision
                """.formatted(PROPERTIES)).param(OWNER, ownerId).param(REVISION, revision)
                .query((rs, _) -> new Latest(rs.getInt(REVISION), objectMapper.readValue(rs.getString(COL_PROPERTIES), StructuralDefinitions.class)))
                .list();
    }

    /** What a revision belongs to, and the column naming it. */
    public enum Owner {
        /** An item type. */
        ITEM_TYPE("item_type_id"),

        /** A trait. */
        TRAIT("trait_id"),

        /** A link type. */
        LINK_TYPE("link_type_id");

        private final String column;

        Owner(String column) {
            this.column = column;
        }
    }

    /**
     * Adds a revision.
     *
     * @param owner what it belongs to
     * @param ownerId its id
     * @param revision the revision
     * @param schemaRevision the schema revision it's part of
     * @param definitions its definitions
     */
    public void insert(Owner owner, UUID ownerId, int revision, long schemaRevision, StructuralDefinitions definitions) {
        jdbcClient.sql("INSERT INTO schema_structural_revision (" + owner.column
                        + ", revision, schema_revision, properties) VALUES (:owner, :revision, :schemaRevision, CAST(:properties AS jsonb))")
                .param(OWNER, ownerId).param(REVISION, revision).param(SCHEMA_REVISION, schemaRevision)
                .param(COL_PROPERTIES, objectMapper.writeValueAsString(definitions)).update();
    }

    /**
     * Updates a revision's copy in place: for changes that need no new revision.
     *
     * @param ownerId what it belongs to
     * @param revision the revision
     * @param schemaRevision the schema revision it's part of
     * @param definitions its definitions
     */
    public void update(UUID ownerId, int revision, long schemaRevision, StructuralDefinitions definitions) {
        jdbcClient.sql("""
                UPDATE schema_structural_revision SET properties = CAST(:properties AS jsonb), schema_revision = :schemaRevision
                WHERE COALESCE(item_type_id, trait_id, link_type_id) = :owner AND revision = :revision
                """).param(OWNER, ownerId).param(REVISION, revision).param(SCHEMA_REVISION, schemaRevision)
                .param(COL_PROPERTIES, objectMapper.writeValueAsString(definitions)).update();
    }
}

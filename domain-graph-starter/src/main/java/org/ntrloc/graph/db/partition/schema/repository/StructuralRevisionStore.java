package org.ntrloc.graph.db.partition.schema.repository;

import org.ntrloc.graph.db.partition.schema.StructuralDefinitions;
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

    /** One of an item type's or trait's revisions (the latest, where a method says so). */
    public record Latest(int revision, StructuralDefinitions definitions) {}

    private static final String OWNER = "owner";

    private final JdbcClient jdbcClient;
    private final ObjectMapper objectMapper;

    public StructuralRevisionStore(JdbcClient jdbcClient, ObjectMapper objectMapper) {
        this.jdbcClient = jdbcClient;
        this.objectMapper = objectMapper;
    }

    /** Each item type's and trait's latest revision, by its id. */
    public Map<UUID, Latest> latest() {
        Map<UUID, Latest> latest = new HashMap<>();
        jdbcClient.sql("""
                SELECT DISTINCT ON (COALESCE(item_type_id, trait_id, link_type_id)) COALESCE(item_type_id, trait_id, link_type_id) AS owner, revision,
                       properties::text AS properties
                FROM schema_structural_revision ORDER BY COALESCE(item_type_id, trait_id, link_type_id), revision DESC
                """)
                .query((org.springframework.jdbc.core.RowCallbackHandler) rs -> latest.put(rs.getObject(OWNER, UUID.class),
                        new Latest(rs.getInt("revision"), objectMapper.readValue(rs.getString("properties"), StructuralDefinitions.class))));
        return latest;
    }

    public Optional<Latest> latest(UUID ownerId) {
        return jdbcClient.sql("""
                SELECT revision, properties::text AS properties FROM schema_structural_revision
                WHERE COALESCE(item_type_id, trait_id, link_type_id) = :owner ORDER BY revision DESC LIMIT 1
                """).param(OWNER, ownerId)
                .query((rs, _) -> new Latest(rs.getInt("revision"), objectMapper.readValue(rs.getString("properties"), StructuralDefinitions.class)))
                .optional();
    }

    /** An item type's or trait's revisions from `revision` on, oldest first. */
    public java.util.List<Latest> from(UUID ownerId, int revision) {
        return jdbcClient.sql("""
                SELECT revision, properties::text AS properties FROM schema_structural_revision
                WHERE COALESCE(item_type_id, trait_id, link_type_id) = :owner AND revision >= :revision ORDER BY revision
                """).param(OWNER, ownerId).param("revision", revision)
                .query((rs, _) -> new Latest(rs.getInt("revision"), objectMapper.readValue(rs.getString("properties"), StructuralDefinitions.class)))
                .list();
    }

    /** What a revision belongs to, and the column naming it. */
    public enum Owner {
        ITEM_TYPE("item_type_id"), TRAIT("trait_id"), LINK_TYPE("link_type_id");

        private final String column;

        Owner(String column) {
            this.column = column;
        }
    }

    public void insert(Owner owner, UUID ownerId, int revision, long schemaRevision, StructuralDefinitions definitions) {
        jdbcClient.sql("INSERT INTO schema_structural_revision (" + owner.column
                        + ", revision, schema_revision, properties) VALUES (:owner, :revision, :schemaRevision, CAST(:properties AS jsonb))")
                .param(OWNER, ownerId).param("revision", revision).param("schemaRevision", schemaRevision)
                .param("properties", objectMapper.writeValueAsString(definitions)).update();
    }

    /**
     * Takes properties that no longer exist out of every revision's copy (docs/ntrloc-schema-evolution-plan.md step
     * 3.3): a removed property is as if it never existed, so no item is judged by it.
     */
    public void dropRemovedProperties() {
        jdbcClient.sql("""
                UPDATE schema_structural_revision r
                SET properties = jsonb_set(r.properties, '{properties}', COALESCE((
                        SELECT jsonb_agg(p.value ORDER BY p.ordinality)
                        FROM jsonb_array_elements(r.properties -> 'properties') WITH ORDINALITY p
                        WHERE EXISTS (SELECT 1 FROM schema_property sp WHERE sp.id = (p.value ->> 'id')::uuid)), '[]'::jsonb))
                WHERE EXISTS (
                        SELECT 1 FROM jsonb_array_elements(r.properties -> 'properties') p
                        WHERE NOT EXISTS (SELECT 1 FROM schema_property sp WHERE sp.id = (p.value ->> 'id')::uuid))
                """).update();
    }

    /** Updates a revision's copy in place: for changes that need no new revision. */
    public void update(UUID ownerId, int revision, long schemaRevision, StructuralDefinitions definitions) {
        jdbcClient.sql("""
                UPDATE schema_structural_revision SET properties = CAST(:properties AS jsonb), schema_revision = :schemaRevision
                WHERE COALESCE(item_type_id, trait_id, link_type_id) = :owner AND revision = :revision
                """).param(OWNER, ownerId).param("revision", revision).param("schemaRevision", schemaRevision)
                .param("properties", objectMapper.writeValueAsString(definitions)).update();
    }
}

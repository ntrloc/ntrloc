/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package org.ntrloc.graph.configuration.schema.binarytype;

import org.ntrloc.graph.configuration.schema.PropertyType;
import org.ntrloc.graph.configuration.schema.PropertyUsage;
import org.springframework.jdbc.core.RowCallbackHandler;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.lang.Nullable;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

/** The binary schema registry's tables (schema_binary_*): types, traits, link types and their properties. */
@Component
class BinarySchemaStore implements BinarySchemaStoreReader, BinarySchemaStoreWriter {

    private static final String DESCRIPTION = "description";

    private static final long LOCK_KEY = 0x62696e5f74797065L; // "bin_type"

    private final JdbcClient jdbcClient;

    BinarySchemaStore(JdbcClient jdbcClient) {
        this.jdbcClient = jdbcClient;
    }

    @Override
    public BinarySchema load() {
        Map<UUID, List<UUID>> traitIdsByType = new HashMap<>();
        jdbcClient.sql("SELECT binary_type_id, trait_id FROM schema_binary_type_trait ORDER BY binary_type_id, trait_id")
                .query((RowCallbackHandler) rs -> traitIdsByType.computeIfAbsent(rs.getObject(1, UUID.class), _ -> new ArrayList<>())
                        .add(rs.getObject(2, UUID.class)));
        Map<UUID, List<String>> mimeTypesByType = new HashMap<>();
        jdbcClient.sql("SELECT binary_type_id, mime_type FROM schema_binary_type_mime ORDER BY mime_type")
                .query((RowCallbackHandler) rs -> mimeTypesByType.computeIfAbsent(rs.getObject(1, UUID.class), _ -> new ArrayList<>())
                        .add(rs.getString(2)));

        List<BinaryType> types = jdbcClient.sql("SELECT id, name, description, supertype_id, abstract FROM schema_binary_type ORDER BY name")
                .query((rs, _) -> {
                    UUID id = rs.getObject("id", UUID.class);
                    return new BinaryType(id, rs.getString("name"), rs.getString(DESCRIPTION),
                            rs.getObject("supertype_id", UUID.class), rs.getBoolean("abstract"),
                            traitIdsByType.getOrDefault(id, List.of()), mimeTypesByType.getOrDefault(id, List.of()));
                })
                .list();
        List<BinaryTrait> traits = jdbcClient.sql("SELECT id, name, description FROM schema_binary_trait ORDER BY name")
                .query((rs, _) -> new BinaryTrait(rs.getObject("id", UUID.class), rs.getString("name"), rs.getString(DESCRIPTION)))
                .list();
        Map<UUID, List<BinaryLinkPerspective>> perspectivesByLink = new LinkedHashMap<>();
        jdbcClient.sql("SELECT id FROM schema_binary_binary_link ORDER BY id")
                .query((RowCallbackHandler) rs -> perspectivesByLink.put(rs.getObject(1, UUID.class), new ArrayList<>()));
        jdbcClient.sql("""
                        SELECT id, link_definition_id, entity_id, name, description, minimum_cardinality, maximum_cardinality
                        FROM schema_binary_binary_link_perspective ORDER BY id
                        """)
                .query((RowCallbackHandler) rs -> perspectivesByLink.get(rs.getObject("link_definition_id", UUID.class))
                        .add(new BinaryLinkPerspective(rs.getObject("id", UUID.class), rs.getObject("link_definition_id", UUID.class),
                                rs.getObject("entity_id", UUID.class), rs.getString("name"), rs.getString(DESCRIPTION),
                                rs.getInt("minimum_cardinality"), rs.getObject("maximum_cardinality", Integer.class))));
        List<BinaryLinkType> linkTypes = perspectivesByLink.entrySet().stream()
                .map(e -> new BinaryLinkType(e.getKey(), e.getValue()))
                .toList();
        List<BinaryPropertyDefinition> properties = jdbcClient.sql("""
                        SELECT id, name, description, type, usage, parent_type_id, parent_trait_id, parent_link_id
                        FROM schema_binary_property ORDER BY name
                        """)
                .query((rs, _) -> new BinaryPropertyDefinition(rs.getObject("id", UUID.class), rs.getString("name"),
                        rs.getString(DESCRIPTION), PropertyType.valueOf(rs.getString("type")),
                        PropertyUsage.valueOf(rs.getString("usage")), rs.getObject("parent_type_id", UUID.class),
                        rs.getObject("parent_trait_id", UUID.class), rs.getObject("parent_link_id", UUID.class)))
                .list();
        return new BinarySchema(types, traits, linkTypes, properties);
    }

    @Override
    public void lock() {
        jdbcClient.sql("SELECT pg_advisory_xact_lock(:key)").param("key", LOCK_KEY).query((rs, _) -> 0).single();
    }

    @Override
    public UUID putTrait(String name, @Nullable String description) {
        return jdbcClient.sql("""
                        INSERT INTO schema_binary_trait (name, description) VALUES (:name, :description)
                        ON CONFLICT (name) DO UPDATE SET description = EXCLUDED.description
                        RETURNING id
                        """)
                .param("name", name).param(DESCRIPTION, description)
                .query(UUID.class).single();
    }

    @Override
    public UUID putType(String name, @Nullable String description, boolean isAbstract) {
        return jdbcClient.sql("""
                        INSERT INTO schema_binary_type (name, description, abstract) VALUES (:name, :description, :abstract)
                        ON CONFLICT (name) DO UPDATE SET description = EXCLUDED.description, abstract = EXCLUDED.abstract
                        RETURNING id
                        """)
                .param("name", name).param(DESCRIPTION, description).param("abstract", isAbstract)
                .query(UUID.class).single();
    }

    @Override
    public void setSupertype(UUID typeId, @Nullable UUID supertypeId) {
        jdbcClient.sql("UPDATE schema_binary_type SET supertype_id = :supertypeId WHERE id = :id")
                .param("supertypeId", supertypeId).param("id", typeId)
                .update();
    }

    @Override
    public void replaceTypeTraits(Map<UUID, ? extends Collection<UUID>> traitIdsByType) {
        jdbcClient.sql("DELETE FROM schema_binary_type_trait").update();
        traitIdsByType.forEach((typeId, traitIds) -> traitIds.forEach(traitId ->
                jdbcClient.sql("INSERT INTO schema_binary_type_trait (binary_type_id, trait_id) VALUES (:typeId, :traitId)")
                        .param("typeId", typeId).param("traitId", traitId)
                        .update()));
    }

    @Override
    public void replaceMimeTypes(Map<String, UUID> typeIdByMimeType) {
        jdbcClient.sql("DELETE FROM schema_binary_type_mime").update();
        typeIdByMimeType.forEach((mimeType, typeId) ->
                jdbcClient.sql("INSERT INTO schema_binary_type_mime (mime_type, binary_type_id) VALUES (:mimeType, :typeId)")
                        .param("mimeType", mimeType).param("typeId", typeId)
                        .update());
    }

    @Override
    public Optional<UUID> linkOf(UUID entityId, String perspectiveName) {
        return jdbcClient.sql("SELECT link_definition_id FROM schema_binary_binary_link_perspective WHERE entity_id = :entityId AND name = :name")
                .param("entityId", entityId).param("name", perspectiveName)
                .query(UUID.class).optional();
    }

    @Override
    public UUID putLink() {
        return jdbcClient.sql("INSERT INTO schema_binary_binary_link DEFAULT VALUES RETURNING id").query(UUID.class).single();
    }

    @Override
    public UUID putPerspective(UUID linkId, UUID entityId, String name, @Nullable String description, int minCardinality,
                               @Nullable Integer maxCardinality) {
        return jdbcClient.sql("""
                        INSERT INTO schema_binary_binary_link_perspective
                            (link_definition_id, entity_id, name, description, minimum_cardinality, maximum_cardinality)
                        VALUES (:linkId, :entityId, :name, :description, :min, :max)
                        ON CONFLICT (entity_id, name) DO UPDATE SET description = EXCLUDED.description,
                            minimum_cardinality = EXCLUDED.minimum_cardinality, maximum_cardinality = EXCLUDED.maximum_cardinality
                        RETURNING id
                        """)
                .param("linkId", linkId).param("entityId", entityId).param("name", name).param(DESCRIPTION, description)
                .param("min", minCardinality).param("max", maxCardinality)
                .query(UUID.class).single();
    }

    @Override
    public UUID putProperty(PropertyParent parent, String name, @Nullable String description, PropertyType type,
                            PropertyUsage usage) {
        String column = switch (parent.kind()) {
            case TYPE -> "parent_type_id";
            case TRAIT -> "parent_trait_id";
            case LINK -> "parent_link_id";
        };
        return jdbcClient.sql("""
                        INSERT INTO schema_binary_property (name, description, type, usage, %1$s)
                        VALUES (:name, :description, :type, :usage, :parentId)
                        ON CONFLICT (%1$s, name) WHERE %1$s IS NOT NULL
                        DO UPDATE SET description = EXCLUDED.description, type = EXCLUDED.type, usage = EXCLUDED.usage
                        RETURNING id
                        """.formatted(column))
                .param("name", name).param(DESCRIPTION, description).param("type", type.name())
                .param("usage", usage.name()).param("parentId", parent.id())
                .query(UUID.class).single();
    }

    @Override
    public void retainProperties(Collection<UUID> propertyIds) {
        if (propertyIds.isEmpty()) {
            jdbcClient.sql("DELETE FROM schema_binary_property").update();
        } else {
            jdbcClient.sql("DELETE FROM schema_binary_property WHERE id NOT IN (:ids)")
                    .param("ids", List.copyOf(propertyIds))
                    .update();
        }
    }
}

/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package org.ntrloc.graph.inventory.binary;

import org.ntrloc.graph.configuration.schema.PropertyType;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.lang.Nullable;
import org.springframework.stereotype.Component;

import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

// Discovered binary properties (docs/ntrloc-dynamic-properties-design-notes.md §10), counted on the binaries: per binary
// type, how many of its binaries' fields documents hold each dot-path. Kept by BinaryStore as a binary is stored and as
// its metadata is extracted again, in the same transaction; what items hold plays no part (binary space plan §10).
// binary_dynamic_property is the global catalog of paths, each with the type first observed for it.
@Component
class BinaryDynamicPropertyRegistrar {

    private static final String PARAM_BINARY_TYPE_ID = "binaryTypeId";
    private static final String PARAM_DYNAMIC_PROPERTY_ID = "dynamicPropertyId";

    private final JdbcClient jdbcClient;

    BinaryDynamicPropertyRegistrar(JdbcClient jdbcClient) {
        this.jdbcClient = jdbcClient;
    }

    /** A new binary of this type, with this fields document. */
    void onStored(UUID binaryTypeId, @Nullable Map<String, Object> fields) {
        flattenPaths(fields).forEach((path, type) -> increment(binaryTypeId, path, type));
    }

    /** A binary of this type whose fields document changed from old to new. */
    void onMetadataChanged(UUID binaryTypeId, @Nullable Map<String, Object> oldFields, @Nullable Map<String, Object> newFields) {
        Map<String, PropertyType> oldPaths = flattenPaths(oldFields);
        Map<String, PropertyType> newPaths = flattenPaths(newFields);
        Set<String> removed = new HashSet<>(oldPaths.keySet());
        removed.removeAll(newPaths.keySet());
        removed.forEach(path -> decrement(binaryTypeId, path, oldPaths.get(path)));
        newPaths.forEach((path, type) -> {
            if (!oldPaths.containsKey(path)) increment(binaryTypeId, path, type);
        });
    }

    /** The paths some binary of this type holds now, by path. */
    List<DiscoveredBinaryProperty> of(UUID binaryTypeId) {
        return jdbcClient.sql("""
                        SELECT p.path, p.type FROM binary_type_dynamic_property t
                        JOIN binary_dynamic_property p ON p.id = t.dynamic_property_id
                        WHERE t.binary_type_id = :binaryTypeId ORDER BY p.path
                        """)
                .param(PARAM_BINARY_TYPE_ID, binaryTypeId)
                .query((rs, _) -> new DiscoveredBinaryProperty(rs.getString("path"), PropertyType.valueOf(rs.getString("type"))))
                .list();
    }

    // Dot-paths to scalars, each with a type inferred from its value. Lists and nulls carry none and are skipped.
    private static Map<String, PropertyType> flattenPaths(@Nullable Map<String, Object> fields) {
        Map<String, PropertyType> result = new HashMap<>();
        if (fields != null) flattenPaths(fields, "", result);
        return result;
    }

    @SuppressWarnings("unchecked")
    private static void flattenPaths(Map<String, Object> node, String pathPrefix, Map<String, PropertyType> result) {
        node.forEach((key, value) -> {
            String path = pathPrefix.isEmpty() ? key : pathPrefix + "." + key;
            switch (value) {
                case null -> { /* no type to infer */ }
                case Map<?, ?> child -> flattenPaths((Map<String, Object>) child, path, result);
                case List<?> _ -> { /* structured list elements: not modeled yet (design-notes section 6) */ }
                case String _ -> result.put(path, PropertyType.STRING);
                case Boolean _ -> result.put(path, PropertyType.BOOLEAN);
                case Double _ -> result.put(path, PropertyType.DECIMAL);
                case Number _ -> result.put(path, PropertyType.INTEGER);
                default -> { /* unrecognized JSON scalar shape */ }
            }
        });
    }

    // A unique-constraint upsert: concurrent first observations of a path race safely into one record, and the type
    // first observed stays.
    private UUID catalogId(String path, PropertyType type) {
        jdbcClient.sql("INSERT INTO binary_dynamic_property (path, type) VALUES (:path, :type) ON CONFLICT (path) DO NOTHING")
                .param("path", path).param("type", type.name()).update();
        return jdbcClient.sql("SELECT id FROM binary_dynamic_property WHERE path = :path").param("path", path).query(UUID.class).single();
    }

    private void increment(UUID binaryTypeId, String path, PropertyType type) {
        jdbcClient.sql("""
                        INSERT INTO binary_type_dynamic_property (binary_type_id, dynamic_property_id, reference_count)
                        VALUES (:binaryTypeId, :dynamicPropertyId, 1)
                        ON CONFLICT (binary_type_id, dynamic_property_id)
                        DO UPDATE SET reference_count = binary_type_dynamic_property.reference_count + 1
                        """)
                .param(PARAM_BINARY_TYPE_ID, binaryTypeId).param(PARAM_DYNAMIC_PROPERTY_ID, catalogId(path, type)).update();
    }

    // Two statements: the table has no CHECK (reference_count > 0), so the decrement can reach zero before the delete.
    private void decrement(UUID binaryTypeId, String path, PropertyType type) {
        UUID dynamicPropertyId = catalogId(path, type);
        jdbcClient.sql("""
                        UPDATE binary_type_dynamic_property SET reference_count = reference_count - 1
                        WHERE binary_type_id = :binaryTypeId AND dynamic_property_id = :dynamicPropertyId
                        """)
                .param(PARAM_BINARY_TYPE_ID, binaryTypeId).param(PARAM_DYNAMIC_PROPERTY_ID, dynamicPropertyId).update();
        jdbcClient.sql("""
                        DELETE FROM binary_type_dynamic_property
                        WHERE binary_type_id = :binaryTypeId AND dynamic_property_id = :dynamicPropertyId AND reference_count <= 0
                        """)
                .param(PARAM_BINARY_TYPE_ID, binaryTypeId).param(PARAM_DYNAMIC_PROPERTY_ID, dynamicPropertyId).update();
    }
}

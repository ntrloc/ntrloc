/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package org.ntrloc.graph.configuration.schema.type;

import org.ntrloc.graph.configuration.schema.list.ControlledListStore;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;
import tools.jackson.databind.ObjectMapper;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * The schema as it's stored, one element per row of the schema's own tables: what SchemaHistory compares before and
 * after a batch of schema changes. Each element is keyed {@code <kind>:<id>} (a trait implementation
 * {@code <kind>:<item type>:<trait>}), with its columns as they are; a controlled list carries its values too, in their order.
 */
@Component
public class SchemaElements {

    /**
     * One element: its key and kind, every id it names, and its fields.
     *
     * @param key its key
     * @param kind its kind
     * @param refs every id it names
     * @param fields its columns
     */
    public record Element(String key, String kind, List<UUID> refs, Map<String, Object> fields) {}

    private record Table(String name, String kind, List<String> keyColumns) {}

    private static final List<Table> TABLES = List.of(
            new Table("schema_item", "item-type", List.of("id")),
            new Table("schema_trait", "trait", List.of("id")),
            new Table("schema_item_trait", "trait-implementation", List.of("item_id", "trait_id")),
            new Table("schema_item_item_link", "link", List.of("id")),
            new Table("schema_item_item_link_perspective", "perspective", List.of("id")),
            new Table("schema_item_binary_link", "binary-link", List.of("id")),
            new Table("schema_item_binary_link_perspective", "binary-link-perspective", List.of("id")),
            new Table("schema_property_group", "property-group", List.of("id")),
            new Table("schema_property", "property", List.of("id")),
            new Table("schema_controlled_list", "controlled-list", List.of("id")),
            new Table("schema_state_machine", "state-machine", List.of("id")),
            new Table("schema_state", "state", List.of("id")),
            new Table("schema_state_transition", "transition", List.of("id")));

    private final JdbcClient jdbcClient;
    private final ObjectMapper objectMapper;

    /**
     * Creates the snapshotter.
     *
     * @param jdbcClient runs the SQL
     * @param objectMapper reads JSON columns
     */
    public SchemaElements(JdbcClient jdbcClient, ObjectMapper objectMapper) {
        this.jdbcClient = jdbcClient;
        this.objectMapper = objectMapper;
    }

    /**
     * Every element, by key.
     *
     * @return the elements
     */
    public Map<String, Element> snapshot() {
        Map<String, Element> elements = new LinkedHashMap<>();
        for (Table table : TABLES) {
            for (Map<String, Object> row : rows(table.name())) {
                if (table.name().equals("schema_controlled_list")) row.put("values", listValues(UUID.fromString((String) row.get("id"))));
                StringBuilder key = new StringBuilder(table.kind());
                for (String column : table.keyColumns()) key.append(':').append(row.get(column));
                elements.put(key.toString(), new Element(key.toString(), table.kind(), refs(row), row));
            }
        }
        return elements;
    }

    @SuppressWarnings("unchecked")
    private List<Map<String, Object>> rows(String table) {
        return jdbcClient.sql("SELECT row_to_json(t)::text AS row FROM " + table + " t ORDER BY 1")
                .query((rs, _) -> (Map<String, Object>) objectMapper.readValue(rs.getString("row"), LinkedHashMap.class))
                .list();
    }

    private List<Map<String, Object>> listValues(UUID listId) {
        return jdbcClient.sql("SELECT value::text AS value, label FROM " + ControlledListStore.tableNameFor(listId) + " ORDER BY sort_order, value")
                .query((rs, _) -> {
                    Map<String, Object> value = new LinkedHashMap<>();
                    value.put("value", rs.getString("value"));
                    value.put("label", rs.getString("label"));
                    return value;
                })
                .list();
    }

    /** Every id the row names: its own, and its owner's and parent's. */
    private static List<UUID> refs(Map<String, Object> row) {
        List<UUID> refs = new ArrayList<>();
        row.forEach((column, value) -> {
            if ((column.equals("id") || column.endsWith("_id")) && value instanceof String s) {
                try {
                    refs.add(UUID.fromString(s));
                } catch (IllegalArgumentException notAnId) {
                    // e.g. entry_process_id, a process key rather than an id
                }
            }
        });
        return refs;
    }
}

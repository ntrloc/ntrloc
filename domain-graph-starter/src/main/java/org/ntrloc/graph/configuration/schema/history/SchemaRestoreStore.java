/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package org.ntrloc.graph.configuration.schema.history;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.lang.Nullable;
import org.springframework.stereotype.Component;

import java.util.List;
import java.util.Map;
import java.util.UUID;

/** Removed schema elements and bringing them back. Kinds are SchemaElements' own. */
@Component
public class SchemaRestoreStore {

    private static final String PROPERTY = "property";
    private static final String UPDATE = "UPDATE ";
    private static final String REMOVAL = "removal";

    /**
     * A removed element: its name (a link's is its perspectives'), and where it was (its parent's name), if anywhere.
     *
     * @param kind what kind of element
     * @param id its id
     * @param name its name
     * @param parent its parent's name, if it had one
     * @param removalId the removal that took it
     */
    public record Removed(String kind, UUID id, String name, @Nullable String parent, UUID removalId) {}

    /**
     * A live element whose parent is removed.
     *
     * @param kind what kind of element
     * @param name its name
     * @param parentKind its parent's kind
     * @param parentName its parent's name
     */
    public record Orphan(String kind, String name, String parentKind, String parentName) {}

    /**
     * A name used twice where it must be used once.
     *
     * @param name the name
     * @param where where it's used twice
     */
    public record Duplicate(String name, String where) {}

    private static final Map<String, String> TABLES = Map.ofEntries(
            Map.entry("item-type", "schema_item"),
            Map.entry("trait", "schema_trait"),
            Map.entry("link", "schema_item_item_link"),
            Map.entry("perspective", "schema_item_item_link_perspective"),
            Map.entry("binary-link", "schema_item_binary_link"),
            Map.entry("binary-link-perspective", "schema_item_binary_link_perspective"),
            Map.entry("property-group", "schema_property_group"),
            Map.entry(PROPERTY, "schema_property"),
            Map.entry("controlled-list", "schema_controlled_list"),
            Map.entry("state-machine", "schema_state_machine"),
            Map.entry("state", "schema_state"),
            Map.entry("transition", "schema_state_transition"));

    private static final List<String> NAMED = List.of("item-type", "trait", "perspective", "binary-link-perspective", "property-group", PROPERTY);

    private static final String LINK_NAME = """
            (SELECT string_agg(COALESCE(ei.name, et.name) || '.' || lp.name, ' / ' ORDER BY lp.name)
             FROM schema_item_item_link_perspective lp
             LEFT JOIN schema_item ei ON ei.id = lp.entity_id LEFT JOIN schema_trait et ON et.id = lp.entity_id
             WHERE lp.link_definition_id = %s)""";

    private static final String BINARY_LINK_NAME = """
            (SELECT COALESCE(ei.name, et.name) || '.' || lp.name
             FROM schema_item_binary_link_perspective lp
             LEFT JOIN schema_item ei ON ei.id = lp.entity_id LEFT JOIN schema_trait et ON et.id = lp.entity_id
             WHERE lp.link_definition_id = %s)""";

    private static final String CONTAINER_NAME = """
            COALESCE((SELECT name FROM schema_item WHERE id = c.parent_item_id), (SELECT name FROM schema_trait WHERE id = c.parent_trait_id),
                     (SELECT name FROM schema_property_group WHERE id = c.parent_group_id), %s, %s)"""
            .formatted(LINK_NAME.formatted("c.parent_link_id"), BINARY_LINK_NAME.formatted("c.parent_binary_link_id"));

    private static final String ENTITY_NAME = "COALESCE((SELECT name FROM schema_item WHERE id = c.entity_id), (SELECT name FROM schema_trait WHERE id = c.entity_id))";

    private final JdbcClient jdbcClient;

    /**
     * Creates the store.
     *
     * @param jdbcClient runs the SQL
     */
    public SchemaRestoreStore(JdbcClient jdbcClient) {
        this.jdbcClient = jdbcClient;
    }

    /**
     * Every removed element.
     *
     * @return the elements
     */
    public List<Removed> removed() {
        return jdbcClient.sql("""
                SELECT 'item-type' AS kind, id, name, NULL AS parent, removal_id FROM schema_item WHERE removal_id IS NOT NULL
                UNION ALL SELECT 'trait', id, name, NULL, removal_id FROM schema_trait WHERE removal_id IS NOT NULL
                UNION ALL SELECT 'link', c.id, %s, NULL, removal_id FROM schema_item_item_link c WHERE removal_id IS NOT NULL
                UNION ALL SELECT 'perspective', id, name, %s, removal_id FROM schema_item_item_link_perspective c WHERE removal_id IS NOT NULL
                UNION ALL SELECT 'binary-link', c.id, %s, NULL, removal_id FROM schema_item_binary_link c WHERE removal_id IS NOT NULL
                UNION ALL SELECT 'binary-link-perspective', id, name, %s, removal_id FROM schema_item_binary_link_perspective c
                    WHERE removal_id IS NOT NULL
                UNION ALL SELECT 'property-group', id, name, %s, removal_id FROM schema_property_group c WHERE removal_id IS NOT NULL
                UNION ALL SELECT 'property', id, name, %s, removal_id FROM schema_property c WHERE removal_id IS NOT NULL
                UNION ALL SELECT 'controlled-list', id, name, NULL, removal_id FROM schema_controlled_list WHERE removal_id IS NOT NULL
                UNION ALL SELECT 'state-machine', c.id, c.name, i.name, c.removal_id FROM schema_state_machine c
                    JOIN schema_item i ON i.id = c.item_definition_id WHERE c.removal_id IS NOT NULL
                UNION ALL SELECT 'state', c.id, c.name, m.name, c.removal_id FROM schema_state c
                    JOIN schema_state_machine m ON m.id = c.state_machine_id WHERE c.removal_id IS NOT NULL
                UNION ALL SELECT 'transition', c.id, c.name, m.name, c.removal_id FROM schema_state_transition c
                    JOIN schema_state s ON s.id = c.from_state_id JOIN schema_state_machine m ON m.id = s.state_machine_id
                    WHERE c.removal_id IS NOT NULL
                """.formatted(LINK_NAME.formatted("c.id"), ENTITY_NAME, BINARY_LINK_NAME.formatted("c.id"), ENTITY_NAME, CONTAINER_NAME,
                        CONTAINER_NAME))
                .query((rs, _) -> new Removed(rs.getString("kind"), rs.getObject("id", UUID.class), rs.getString("name"),
                        rs.getString("parent"), rs.getObject("removal_id", UUID.class)))
                .list();
    }

    /**
     * Whether elements of this kind have a name of their own to change.
     *
     * @param kind the kind
     * @return whether they do
     */
    public static boolean renameable(String kind) {
        return NAMED.contains(kind);
    }

    /**
     * Renames a removed element of a kind that has a name of its own.
     *
     * @param kind its kind
     * @param id its id
     * @param name its new name
     */
    public void rename(String kind, UUID id, String name) {
        if (!renameable(kind)) throw new IllegalArgumentException("A " + kind + " has no name of its own");
        jdbcClient.sql(UPDATE + TABLES.get(kind) + " SET name = :name WHERE id = :id AND removal_id IS NOT NULL")
                .param("id", id).param("name", name).update();
    }

    /**
     * Brings back the element alone (a link type with its perspectives).
     *
     * @param kind its kind
     * @param id its id
     * @param removal the removal that took it
     */
    public void restoreElement(String kind, UUID id, UUID removal) {
        jdbcClient.sql(UPDATE + TABLES.get(kind) + " SET removal_id = NULL WHERE id = :id AND removal_id = :removal")
                .param("id", id).param(REMOVAL, removal).update();
        String perspectives = switch (kind) {
            case "link" -> "schema_item_item_link_perspective";
            case "binary-link" -> "schema_item_binary_link_perspective";
            default -> null;
        };
        if (perspectives != null) {
            jdbcClient.sql(UPDATE + perspectives + " SET removal_id = NULL WHERE link_definition_id = :id AND removal_id = :removal")
                    .param("id", id).param(REMOVAL, removal).update();
        }
    }

    /**
     * Brings back everything the removal took.
     *
     * @param removal the removal
     */
    public void restoreRemoval(UUID removal) {
        TABLES.values().forEach(table -> jdbcClient.sql(UPDATE + table + " SET removal_id = NULL WHERE removal_id = :removal")
                .param(REMOVAL, removal).update());
    }

    /**
     * Item types and traits in the removal whose names live ones now have, as "item type 'X'".
     *
     * @param removal the removal
     * @return the taken names
     */
    public List<String> takenNames(UUID removal) {
        return jdbcClient.sql("""
                SELECT 'item type ''' || c.name || '''' FROM schema_item c
                WHERE c.removal_id = :removal AND EXISTS (SELECT 1 FROM schema_item o WHERE o.name = c.name AND o.removal_id IS NULL)
                UNION ALL SELECT 'trait ''' || c.name || '''' FROM schema_trait c
                WHERE c.removal_id = :removal AND EXISTS (SELECT 1 FROM schema_trait o WHERE o.name = c.name AND o.removal_id IS NULL)
                """).param(REMOVAL, removal).query(String.class).list();
    }

    /**
     * Live elements whose parent is removed.
     *
     * @return the elements
     */
    public List<Orphan> orphans() {
        return jdbcClient.sql("""
                SELECT %1$s
                UNION ALL SELECT %2$s
                UNION ALL SELECT 'link perspective', c.name,
                    CASE WHEN l.id IS NOT NULL THEN 'link type' WHEN i.id IS NOT NULL THEN 'item type' ELSE 'trait' END,
                    COALESCE(%3$s, i.name, t.name)
                    FROM schema_item_item_link_perspective c
                    LEFT JOIN schema_item_item_link l ON l.id = c.link_definition_id AND l.removal_id IS NOT NULL
                    LEFT JOIN schema_item i ON i.id = c.entity_id AND i.removal_id IS NOT NULL
                    LEFT JOIN schema_trait t ON t.id = c.entity_id AND t.removal_id IS NOT NULL
                    WHERE c.removal_id IS NULL AND COALESCE(l.id, i.id, t.id) IS NOT NULL
                UNION ALL SELECT 'binary link perspective', c.name,
                    CASE WHEN l.id IS NOT NULL THEN 'binary link type' WHEN i.id IS NOT NULL THEN 'item type' ELSE 'trait' END,
                    COALESCE(%4$s, i.name, t.name)
                    FROM schema_item_binary_link_perspective c
                    LEFT JOIN schema_item_binary_link l ON l.id = c.link_definition_id AND l.removal_id IS NOT NULL
                    LEFT JOIN schema_item i ON i.id = c.entity_id AND i.removal_id IS NOT NULL
                    LEFT JOIN schema_trait t ON t.id = c.entity_id AND t.removal_id IS NOT NULL
                    WHERE c.removal_id IS NULL AND COALESCE(l.id, i.id, t.id) IS NOT NULL
                UNION ALL SELECT 'item type', c.name, 'supertype', s.name FROM schema_item c
                    JOIN schema_item s ON s.id = c.supertype_id AND s.removal_id IS NOT NULL WHERE c.removal_id IS NULL
                UNION ALL SELECT 'item type', c.name, 'trait', t.name FROM schema_item c JOIN schema_item_trait it ON it.item_id = c.id
                    JOIN schema_trait t ON t.id = it.trait_id AND t.removal_id IS NOT NULL WHERE c.removal_id IS NULL
                UNION ALL SELECT 'state machine', c.name, 'item type', i.name FROM schema_state_machine c
                    JOIN schema_item i ON i.id = c.item_definition_id AND i.removal_id IS NOT NULL WHERE c.removal_id IS NULL
                UNION ALL SELECT 'state', c.name, 'state machine', m.name FROM schema_state c
                    JOIN schema_state_machine m ON m.id = c.state_machine_id AND m.removal_id IS NOT NULL WHERE c.removal_id IS NULL
                UNION ALL SELECT 'transition', c.name, 'state', s.name FROM schema_state_transition c
                    JOIN schema_state s ON s.id IN (c.from_state_id, c.to_state_id) AND s.removal_id IS NOT NULL WHERE c.removal_id IS NULL
                """.formatted(containedOrphans("schema_property", PROPERTY), containedOrphans("schema_property_group", "property group"),
                        LINK_NAME.formatted("l.id"), BINARY_LINK_NAME.formatted("l.id")))
                .query((rs, _) -> new Orphan(rs.getString(1), rs.getString(2), rs.getString(3), rs.getString(4)))
                .list();
    }

    private static String containedOrphans(String table, String kind) {
        return """
                '%s', c.name,
                    CASE WHEN i.id IS NOT NULL THEN 'item type' WHEN t.id IS NOT NULL THEN 'trait' WHEN g.id IS NOT NULL THEN 'property group'
                         WHEN l.id IS NOT NULL THEN 'link type' ELSE 'binary link type' END,
                    COALESCE(i.name, t.name, g.name, %s, %s)
                    FROM %s c
                    LEFT JOIN schema_item i ON i.id = c.parent_item_id AND i.removal_id IS NOT NULL
                    LEFT JOIN schema_trait t ON t.id = c.parent_trait_id AND t.removal_id IS NOT NULL
                    LEFT JOIN schema_property_group g ON g.id = c.parent_group_id AND g.removal_id IS NOT NULL
                    LEFT JOIN schema_item_item_link l ON l.id = c.parent_link_id AND l.removal_id IS NOT NULL
                    LEFT JOIN schema_item_binary_link bl ON bl.id = c.parent_binary_link_id AND bl.removal_id IS NOT NULL
                    WHERE c.removal_id IS NULL AND COALESCE(i.id, t.id, g.id, l.id, bl.id) IS NOT NULL"""
                .formatted(kind, LINK_NAME.formatted("l.id"), BINARY_LINK_NAME.formatted("bl.id"), table);
    }

    /**
     * Names live siblings share: properties and groups under one parent, perspectives of each kind on one item type or trait.
     *
     * @return the names, with where
     */
    public List<Duplicate> duplicateSiblingNames() {
        return jdbcClient.sql("""
                SELECT c.name, MIN(%s) AS parent FROM (
                    SELECT name, parent_item_id, parent_trait_id, parent_link_id, parent_binary_link_id, parent_group_id
                    FROM schema_property WHERE removal_id IS NULL
                    UNION ALL
                    SELECT name, parent_item_id, parent_trait_id, parent_link_id, parent_binary_link_id, parent_group_id
                    FROM schema_property_group WHERE removal_id IS NULL
                ) c GROUP BY c.name, COALESCE(c.parent_item_id, c.parent_trait_id, c.parent_link_id, c.parent_binary_link_id, c.parent_group_id)
                HAVING count(*) > 1
                UNION ALL
                SELECT c.name, MIN(%s) FROM schema_item_item_link_perspective c WHERE c.removal_id IS NULL
                GROUP BY c.name, c.entity_id HAVING count(*) > 1
                UNION ALL
                SELECT c.name, MIN(%s) FROM schema_item_binary_link_perspective c WHERE c.removal_id IS NULL
                GROUP BY c.name, c.entity_id HAVING count(*) > 1
                """.formatted(CONTAINER_NAME, ENTITY_NAME, ENTITY_NAME))
                .query((rs, _) -> new Duplicate(rs.getString(1), rs.getString(2)))
                .list();
    }

    /** Detaches live properties from removed controlled lists, as removing a list does. */
    public void detachRemovedLists() {
        jdbcClient.sql("""
                UPDATE schema_property SET controlled_list_id = NULL WHERE removal_id IS NULL
                AND controlled_list_id IN (SELECT id FROM schema_controlled_list WHERE removal_id IS NOT NULL)
                """).update();
    }
}

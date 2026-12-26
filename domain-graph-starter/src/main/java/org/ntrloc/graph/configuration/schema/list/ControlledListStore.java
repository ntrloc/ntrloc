/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package org.ntrloc.graph.configuration.schema.list;

import org.ntrloc.graph.configuration.schema.PropertyType;
import org.springframework.boot.sql.init.dependency.DependsOnDatabaseInitialization;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

/**
 * Controlled lists' storage: the schema_controlled_list catalog, one value table per list, and
 * schema_property.controlled_list_id. No checks -- ControlledListService validates before writing.
 */
@Component
@DependsOnDatabaseInitialization
public class ControlledListStore {

    private static final String PARAM_VALUE = "value";
    private static final String PARAM_LABEL = "label";
    private static final String COL_VALUE_TYPE = "value_type";

    /** Batches into multi-row INSERTs so seeding a large list doesn't pay a round trip per value. */
    private static final int BATCH_SIZE = 1000;

    private final JdbcClient jdbcClient;

    /**
     * Creates the store.
     *
     * @param jdbcClient runs the SQL
     */
    public ControlledListStore(JdbcClient jdbcClient) {
        this.jdbcClient = jdbcClient;
    }

    /**
     * A controlled list.
     *
     * @param id its id
     * @param name its name
     * @param valueType its values' type
     */
    public record ControlledList(UUID id, String name, PropertyType valueType) {}

    /**
     * A value to add, with its label.
     *
     * @param value the value
     * @param label its label
     */
    public record ValueEntry(Object value, String label) {}

    /**
     * Creates a list, with its value table.
     *
     * @param name its name
     * @param valueType its values' type
     * @return the list
     */
    public ControlledList createList(String name, PropertyType valueType) {
        UUID listId = jdbcClient.sql(
                        "INSERT INTO schema_controlled_list (name, value_type) VALUES (:name, :valueType) RETURNING id")
                .param("name", name)
                .param("valueType", valueType.name())
                .query(UUID.class).single();

        jdbcClient.sql("""
                CREATE TABLE %s (
                    id         UUID PRIMARY KEY DEFAULT uuidv7(),
                    value      %s NOT NULL,
                    label      TEXT,
                    sort_order INT NOT NULL DEFAULT 0
                )
                """.formatted(tableNameFor(listId), ControlledListValues.columnType(valueType))).update();

        return new ControlledList(listId, name, valueType);
    }

    /**
     * Unchecked single insert, for test fixtures.
     *
     * @param listId the list
     * @param value the value
     * @param label its label
     * @param sortOrder its position
     */
    public void addValue(UUID listId, Object value, String label, int sortOrder) {
        jdbcClient.sql("INSERT INTO %s (value, label, sort_order) VALUES (:value, :label, :sortOrder)"
                        .formatted(tableNameFor(listId)))
                .param(PARAM_VALUE, value)
                .param(PARAM_LABEL, label)
                .param("sortOrder", sortOrder)
                .update();
    }

    /**
     * Sort order is each entry's position in the list.
     *
     * @param listId the list
     * @param entries the values
     */
    public void addValues(UUID listId, List<ValueEntry> entries) {
        String tableName = tableNameFor(listId);
        for (int start = 0; start < entries.size(); start += BATCH_SIZE) {
            List<ValueEntry> batch = entries.subList(start, Math.min(start + BATCH_SIZE, entries.size()));
            StringBuilder sql = new StringBuilder("INSERT INTO ").append(tableName)
                    .append(" (value, label, sort_order) VALUES ");
            Map<String, Object> params = new HashMap<>();
            for (int i = 0; i < batch.size(); i++) {
                if (i > 0) {
                    sql.append(", ");
                }
                sql.append("(:value").append(i).append(", :label").append(i).append(", :sortOrder").append(i).append(")");
                ValueEntry entry = batch.get(i);
                params.put(PARAM_VALUE + i, entry.value());
                params.put(PARAM_LABEL + i, entry.label());
                params.put("sortOrder" + i, start + i);
            }
            jdbcClient.sql(sql.toString()).params(params).update();
        }
    }

    /**
     * Deletes a list's values.
     *
     * @param listId the list
     */
    public void deleteValues(UUID listId) {
        jdbcClient.sql("DELETE FROM " + tableNameFor(listId)).update();
    }

    /**
     * A list's values, in order.
     *
     * @param listId the list
     * @param valueType its values' type
     * @return the values
     */
    public List<AllowedControlledListValue> getValues(UUID listId, PropertyType valueType) {
        return jdbcClient.sql("SELECT value, label FROM %s ORDER BY sort_order, value"
                        .formatted(tableNameFor(listId)))
                .query((rs, _) -> new AllowedControlledListValue(ControlledListValues.read(rs, PARAM_VALUE, valueType), rs.getString(PARAM_LABEL)))
                .list();
    }

    /**
     * The value must already be in the column's type.
     *
     * @param listId the list
     * @param value the value
     * @return whether the list has it
     */
    public boolean containsValue(UUID listId, Object value) {
        return jdbcClient.sql("SELECT 1 FROM %s WHERE value = :value LIMIT 1".formatted(tableNameFor(listId)))
                .param(PARAM_VALUE, value)
                .query(Integer.class)
                .optional()
                .isPresent();
    }

    /**
     * How many values a list has.
     *
     * @param listId the list
     * @return how many
     */
    public int countValues(UUID listId) {
        return jdbcClient.sql("SELECT count(*) FROM " + tableNameFor(listId))
                .query(Integer.class).single();
    }

    /**
     * Every list not removed, by name.
     *
     * @return the lists
     */
    public List<ControlledList> getAllLists() {
        return jdbcClient.sql("SELECT id, name, value_type FROM schema_controlled_list WHERE removal_id IS NULL ORDER BY name")
                .query((rs, _) -> new ControlledList(
                        rs.getObject("id", UUID.class),
                        rs.getString("name"),
                        PropertyType.valueOf(rs.getString(COL_VALUE_TYPE))))
                .list();
    }

    /**
     * A list.
     *
     * @param listId the list
     * @return the list, or empty if it isn't there or is removed
     */
    public Optional<ControlledList> getListById(UUID listId) {
        return jdbcClient.sql("SELECT id, name, value_type FROM schema_controlled_list WHERE id = :id AND removal_id IS NULL")
                .param("id", listId)
                .query((rs, _) -> new ControlledList(
                        rs.getObject("id", UUID.class),
                        rs.getString("name"),
                        PropertyType.valueOf(rs.getString(COL_VALUE_TYPE))))
                .optional();
    }

    /**
     * The list's row, locked until the transaction ends, so what's checked against it can't change before the batch
     * commits.
     *
     * @param listId the list
     * @return the list, or empty
     */
    public Optional<ControlledList> lockList(UUID listId) {
        return jdbcClient.sql("SELECT id, name, value_type FROM schema_controlled_list WHERE id = :id AND removal_id IS NULL FOR UPDATE")
                .param("id", listId)
                .query((rs, _) -> new ControlledList(
                        rs.getObject("id", UUID.class),
                        rs.getString("name"),
                        PropertyType.valueOf(rs.getString(COL_VALUE_TYPE))))
                .optional();
    }

    /**
     * The list a property uses.
     *
     * @param propertyId the property
     * @return the list, or empty if it uses none
     */
    public Optional<ControlledList> getListForProperty(UUID propertyId) {
        return jdbcClient.sql("""
                SELECT cl.id, cl.name, cl.value_type
                FROM schema_controlled_list cl
                JOIN schema_property sp ON sp.controlled_list_id = cl.id
                WHERE sp.id = :propertyId AND cl.removal_id IS NULL
                """)
                .param("propertyId", propertyId)
                .query((rs, _) -> new ControlledList(
                        rs.getObject("id", UUID.class),
                        rs.getString("name"),
                        PropertyType.valueOf(rs.getString(COL_VALUE_TYPE))))
                .optional();
    }

    /**
     * Renames a list.
     *
     * @param listId the list
     * @param name its new name
     */
    public void renameList(UUID listId, String name) {
        jdbcClient.sql("UPDATE schema_controlled_list SET name = :name WHERE id = :id")
                .param("name", name).param("id", listId).update();
    }

    /**
     * Marks the list removed, keeping its values, and detaches every property still using it. A removed property keeps
     * its reference.
     *
     * @param listId the list
     * @param removal the removal
     */
    public void removeList(UUID listId, UUID removal) {
        jdbcClient.sql("UPDATE schema_controlled_list SET removal_id = :removal WHERE id = :id AND removal_id IS NULL")
                .param("id", listId).param("removal", removal).update();
        jdbcClient.sql("UPDATE schema_property SET controlled_list_id = NULL WHERE controlled_list_id = :id AND removal_id IS NULL")
                .param("id", listId).update();
    }

    /**
     * Has a property use a list.
     *
     * @param propertyId the property
     * @param listId the list
     */
    public void setPropertyControlledList(UUID propertyId, UUID listId) {
        jdbcClient.sql("UPDATE schema_property SET controlled_list_id = :listId WHERE id = :id")
                .param("listId", listId)
                .param("id", propertyId)
                .update();
    }

    /**
     * Has a property use no list.
     *
     * @param propertyId the property
     */
    public void clearPropertyControlledList(UUID propertyId) {
        jdbcClient.sql("UPDATE schema_property SET controlled_list_id = NULL WHERE id = :id")
                .param("id", propertyId).update();
    }

    /**
     * A list's value table.
     *
     * @param listId the list
     * @return the table's name
     */
    public static String tableNameFor(UUID listId) {
        return "schema_controlled_list_" + listId.toString().replace("-", "_");
    }
}

/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package org.ntrloc.graph.inventory.item.conformance;

import org.ntrloc.graph.inventory.item.RegisterStore;
import org.ntrloc.graph.configuration.schema.PropertyCardinality;
import org.springframework.jdbc.core.RowCallbackHandler;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.ObjectMapper;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.HashMap;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

/**
 * What the properties in use are per item type or link type, and the reads it's worked out from. Written only by
 * PropertiesInUseService.
 */
@Component
public class PropertiesInUseStore {

    /**
     * The properties in use for one item type or link type.
     *
     * @param cardinalities each property's cardinalities in the revisions in use, by property id
     * @param deprecatedHeld deprecated properties still held
     */
    public record PropertiesInUseRecord(Map<UUID, Set<PropertyCardinality>> cardinalities, Set<UUID> deprecatedHeld) {}

    private static final TypeReference<Map<UUID, Set<PropertyCardinality>>> CARDINALITIES = new TypeReference<>() {};
    private static final String OWNER = "owner";

    private final JdbcClient jdbcClient;
    private final ObjectMapper objectMapper;

    /**
     * Creates the store.
     *
     * @param jdbcClient runs the SQL
     * @param objectMapper writes and reads the cardinalities
     */
    public PropertiesInUseStore(JdbcClient jdbcClient, ObjectMapper objectMapper) {
        this.jdbcClient = jdbcClient;
        this.objectMapper = objectMapper;
    }

    /**
     * The properties in use for an owner.
     *
     * @param ownerId the item type or link type
     * @return its row, or empty
     */
    public Optional<PropertiesInUseRecord> get(UUID ownerId) {
        return jdbcClient.sql("SELECT cardinalities::text AS cardinalities, deprecated_held FROM register_properties_in_use WHERE owner_id = :owner")
                .param(OWNER, ownerId).query(this::record).optional();
    }

    /**
     * Every owner's row, by owner id.
     *
     * @return the rows, by owner id
     */
    public Map<UUID, PropertiesInUseRecord> all() {
        Map<UUID, PropertiesInUseRecord> all = new HashMap<>();
        jdbcClient.sql("SELECT owner_id, cardinalities::text AS cardinalities, deprecated_held FROM register_properties_in_use")
                .query((RowCallbackHandler) rs -> all.put(rs.getObject("owner_id", UUID.class), record(rs, 0)));
        return all;
    }

    /**
     * The properties some item type or link type has as a list or set in a revision in use.
     *
     * @return the properties
     */
    public Set<UUID> heldAsList() {
        return Set.copyOf(jdbcClient.sql("""
                SELECT DISTINCT c.key FROM register_properties_in_use, jsonb_each(cardinalities) c
                WHERE c.value @> '["LIST"]' OR c.value @> '["SET"]'
                """).query((rs, _) -> UUID.fromString(rs.getString(1))).list());
    }

    /**
     * Writes the owner's row; true when it changed.
     *
     * @param ownerId the item type or link type
     * @param properties the properties in use
     * @return whether it changed
     */
    public boolean put(UUID ownerId, PropertiesInUseRecord properties) {
        return jdbcClient.sql("""
                INSERT INTO register_properties_in_use (owner_id, cardinalities, deprecated_held)
                VALUES (:owner, CAST(:cardinalities AS jsonb), :held)
                ON CONFLICT (owner_id) DO UPDATE SET cardinalities = EXCLUDED.cardinalities, deprecated_held = EXCLUDED.deprecated_held
                WHERE (register_properties_in_use.cardinalities, register_properties_in_use.deprecated_held)
                    IS DISTINCT FROM (EXCLUDED.cardinalities, EXCLUDED.deprecated_held)
                """)
                .param(OWNER, ownerId)
                .param("cardinalities", objectMapper.writeValueAsString(properties.cardinalities()))
                .param("held", properties.deprecatedHeld().stream().sorted().toArray(UUID[]::new))
                .update() > 0;
    }

    /**
     * Whether any committed item of this type holds a value for the property.
     *
     * @param itemTypeId the item type
     * @param propertyId the property
     * @return whether any does
     */
    public boolean anyItemHolding(UUID itemTypeId, UUID propertyId) {
        return Boolean.TRUE.equals(jdbcClient.sql("""
                        SELECT EXISTS (SELECT 1 FROM register_item ri JOIN %s rt ON rt.register_item_id = ri.id
                            WHERE ri.item_type_id = :owner AND ri.state = 'COMMITTED' AND jsonb_exists(rt.properties, CAST(:property AS text)))
                        """.formatted(RegisterStore.tableNameFor(itemTypeId)))
                .param(OWNER, itemTypeId).param("property", propertyId.toString())
                .query(Boolean.class).single());
    }

    /**
     * Whether any committed link of this type holds a value for the property.
     *
     * @param linkTypeId the link type
     * @param propertyId the property
     * @return whether any does
     */
    public boolean anyLinkHolding(UUID linkTypeId, UUID propertyId) {
        return Boolean.TRUE.equals(jdbcClient.sql("""
                SELECT EXISTS (SELECT 1 FROM register_item_item_link rl JOIN %s rt ON rt.register_link_id = rl.id
                    WHERE rl.state = 'COMMITTED' AND jsonb_exists(rt.properties, CAST(:property AS text)))
                """.formatted(RegisterStore.linkTableNameFor(linkTypeId))).param("property", propertyId.toString()).query(Boolean.class).single());
    }

    private PropertiesInUseRecord record(ResultSet rs, int row) throws SQLException {
        return new PropertiesInUseRecord(objectMapper.readValue(rs.getString("cardinalities"), CARDINALITIES),
                Set.of((UUID[]) rs.getArray("deprecated_held").getArray()));
    }
}

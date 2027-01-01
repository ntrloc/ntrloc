/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package org.ntrloc.graph.peering.exchange.inbound;

import org.ntrloc.graph.peering.ForeignOrigin;
import org.ntrloc.graph.peering.LentKind;
import org.ntrloc.graph.peering.PeeringOrigins;
import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

import org.springframework.jdbc.core.simple.JdbcClient;

/**
 * peering_type_origin / peering_item_origin (V1_0_0_1__baseline.sql): what's foreign here, for the starter, which reads
 * and writes it through PeeringOrigins and PeeringOriginWriter (without peering, its defaults say nothing is).
 */
public class PeeringOriginStore implements PeeringOrigins, PeeringOriginWriter {

    private static final String PARAM_ITEM_TYPE_ID = "itemTypeId";
    private static final String PARAM_SOURCE = "source";
    private static final String PARAM_ITEM_ID = "itemId";
    private static final String PARAM_TRAIT_ID = "traitId";

    private final JdbcClient jdbcClient;

    /**
     * Creates the store.
     *
     * @param jdbcClient runs the SQL
     */
    public PeeringOriginStore(JdbcClient jdbcClient) {
        this.jdbcClient = jdbcClient;
    }

    @Override
    public Optional<ForeignOrigin> typeOrigin(UUID itemTypeId) {
        return jdbcClient.sql("SELECT source, origin_type_id FROM peering_type_origin WHERE item_type_id = :itemTypeId")
                .param(PARAM_ITEM_TYPE_ID, itemTypeId)
                .query((rs, _) -> new ForeignOrigin(rs.getString(PARAM_SOURCE), rs.getObject("origin_type_id", UUID.class)))
                .optional();
    }

    @Override
    public Optional<LentKind> kind(UUID itemTypeId) {
        return jdbcClient.sql("SELECT kind FROM peering_type_origin WHERE item_type_id = :itemTypeId")
                .param(PARAM_ITEM_TYPE_ID, itemTypeId).query(String.class).optional().map(LentKind::valueOf);
    }

    @Override
    public Set<UUID> foreignTypeIds() {
        return Set.copyOf(jdbcClient.sql("SELECT item_type_id FROM peering_type_origin").query(UUID.class).list());
    }

    @Override
    public Optional<UUID> localTypeId(ForeignOrigin origin) {
        return jdbcClient.sql("SELECT item_type_id FROM peering_type_origin WHERE source = :source AND origin_type_id = :id")
                .param(PARAM_SOURCE, origin.source())
                .param("id", origin.id())
                .query(UUID.class)
                .optional();
    }

    @Override
    public List<UUID> proxiesFrom(String source) {
        return jdbcClient.sql("SELECT item_id FROM peering_item_origin WHERE source = :source ORDER BY item_id")
                .param(PARAM_SOURCE, source).query(UUID.class).list();
    }

    @Override
    public List<UUID> lentTypesFrom(String source) {
        return jdbcClient.sql("""
                SELECT t.item_type_id FROM peering_type_origin t JOIN schema_item s ON s.id = t.item_type_id
                WHERE t.source = :source AND s.removal_id IS NULL ORDER BY s.name
                """).param(PARAM_SOURCE, source).query(UUID.class).list();
    }

    @Override
    public Optional<ForeignOrigin> itemOrigin(UUID itemId) {
        return jdbcClient.sql("SELECT source, origin_item_id FROM peering_item_origin WHERE item_id = :itemId")
                .param(PARAM_ITEM_ID, itemId)
                .query((rs, _) -> new ForeignOrigin(rs.getString(PARAM_SOURCE), rs.getObject("origin_item_id", UUID.class)))
                .optional();
    }

    @Override
    public Map<UUID, ForeignOrigin> itemOrigins(Collection<UUID> itemIds) {
        Map<UUID, ForeignOrigin> origins = new HashMap<>();
        if (itemIds.isEmpty()) return origins;
        jdbcClient.sql("SELECT item_id, source, origin_item_id FROM peering_item_origin WHERE item_id IN (:itemIds)")
                .param("itemIds", List.copyOf(itemIds))
                .query((rs, _) -> origins.put(rs.getObject("item_id", UUID.class),
                        new ForeignOrigin(rs.getString(PARAM_SOURCE), rs.getObject("origin_item_id", UUID.class))))
                .list();
        return origins;
    }

    @Override
    public Optional<UUID> localItemId(ForeignOrigin origin) {
        return jdbcClient.sql("SELECT item_id FROM peering_item_origin WHERE source = :source AND origin_item_id = :id")
                .param(PARAM_SOURCE, origin.source())
                .param("id", origin.id())
                .query(UUID.class)
                .optional();
    }

    @Override
    public void recordTypeOrigin(UUID itemTypeId, ForeignOrigin origin, LentKind kind) {
        jdbcClient.sql("""
                INSERT INTO peering_type_origin (item_type_id, source, origin_type_id, kind) VALUES (:itemTypeId, :source, :id, :kind)
                """)
                .param(PARAM_ITEM_TYPE_ID, itemTypeId)
                .param("kind", kind.name())
                .param(PARAM_SOURCE, origin.source())
                .param("id", origin.id())
                .update();
    }

    @Override
    public void setTypeKind(UUID itemTypeId, LentKind kind) {
        jdbcClient.sql("UPDATE peering_type_origin SET kind = :kind WHERE item_type_id = :itemTypeId")
                .param(PARAM_ITEM_TYPE_ID, itemTypeId).param("kind", kind.name()).update();
    }

    @Override
    public void remapTypeOrigin(ForeignOrigin origin, UUID itemTypeId, LentKind kind) {
        jdbcClient.sql("""
                UPDATE peering_type_origin SET item_type_id = :itemTypeId, kind = :kind WHERE source = :source AND origin_type_id = :id
                """)
                .param(PARAM_ITEM_TYPE_ID, itemTypeId).param("kind", kind.name())
                .param(PARAM_SOURCE, origin.source()).param("id", origin.id())
                .update();
    }

    @Override
    public Set<UUID> foreignTraitIds() {
        return Set.copyOf(jdbcClient.sql("SELECT trait_id FROM peering_trait_origin").query(UUID.class).list());
    }

    @Override
    public Optional<ForeignOrigin> traitOrigin(UUID traitId) {
        return jdbcClient.sql("SELECT source, origin_trait_id FROM peering_trait_origin WHERE trait_id = :traitId")
                .param(PARAM_TRAIT_ID, traitId)
                .query((rs, _) -> new ForeignOrigin(rs.getString(PARAM_SOURCE), rs.getObject("origin_trait_id", UUID.class)))
                .optional();
    }

    @Override
    public Optional<UUID> localTraitId(ForeignOrigin origin) {
        return jdbcClient.sql("SELECT trait_id FROM peering_trait_origin WHERE source = :source AND origin_trait_id = :id")
                .param(PARAM_SOURCE, origin.source()).param("id", origin.id())
                .query(UUID.class).optional();
    }

    @Override
    public List<UUID> lentTraitsFrom(String source) {
        return jdbcClient.sql("""
                SELECT t.trait_id FROM peering_trait_origin t JOIN schema_trait s ON s.id = t.trait_id
                WHERE t.source = :source AND s.removal_id IS NULL ORDER BY s.name
                """).param(PARAM_SOURCE, source).query(UUID.class).list();
    }

    @Override
    public void recordTraitOrigin(UUID traitId, ForeignOrigin origin) {
        jdbcClient.sql("INSERT INTO peering_trait_origin (trait_id, source, origin_trait_id) VALUES (:traitId, :source, :id)")
                .param(PARAM_TRAIT_ID, traitId).param(PARAM_SOURCE, origin.source()).param("id", origin.id())
                .update();
    }

    @Override
    public void remapTraitOrigin(ForeignOrigin origin, UUID traitId) {
        jdbcClient.sql("UPDATE peering_trait_origin SET trait_id = :traitId WHERE source = :source AND origin_trait_id = :id")
                .param(PARAM_TRAIT_ID, traitId).param(PARAM_SOURCE, origin.source()).param("id", origin.id())
                .update();
    }

    @Override
    public Optional<ForeignOrigin> propertyOrigin(UUID propertyId) {
        return jdbcClient.sql("SELECT source, origin_property_id FROM peering_property_origin WHERE property_id = :id")
                .param("id", propertyId)
                .query((rs, _) -> new ForeignOrigin(rs.getString(PARAM_SOURCE), rs.getObject("origin_property_id", UUID.class)))
                .optional();
    }

    @Override
    public Optional<UUID> localPropertyId(ForeignOrigin origin) {
        return jdbcClient.sql("SELECT property_id FROM peering_property_origin WHERE source = :source AND origin_property_id = :id")
                .param(PARAM_SOURCE, origin.source()).param("id", origin.id()).query(UUID.class).optional();
    }

    @Override
    public void recordPropertyOrigin(UUID propertyId, ForeignOrigin origin) {
        jdbcClient.sql("""
                DELETE FROM peering_property_origin WHERE property_id = :propertyId OR (source = :source AND origin_property_id = :id)
                """).param("propertyId", propertyId).param(PARAM_SOURCE, origin.source()).param("id", origin.id()).update();
        jdbcClient.sql("INSERT INTO peering_property_origin (property_id, source, origin_property_id) VALUES (:propertyId, :source, :id)")
                .param("propertyId", propertyId).param(PARAM_SOURCE, origin.source()).param("id", origin.id()).update();
    }

    @Override
    public Optional<ForeignOrigin> linkOrigin(UUID linkId) {
        return jdbcClient.sql("SELECT source, origin_link_id FROM peering_link_origin WHERE link_id = :id").param("id", linkId)
                .query((rs, _) -> new ForeignOrigin(rs.getString(PARAM_SOURCE), rs.getObject("origin_link_id", UUID.class))).optional();
    }

    @Override
    public Optional<UUID> localLinkId(ForeignOrigin origin) {
        return jdbcClient.sql("SELECT link_id FROM peering_link_origin WHERE source = :source AND origin_link_id = :id")
                .param(PARAM_SOURCE, origin.source()).param("id", origin.id()).query(UUID.class).optional();
    }

    @Override
    public void recordLinkOrigin(UUID linkId, ForeignOrigin origin) {
        jdbcClient.sql("INSERT INTO peering_link_origin (link_id, source, origin_link_id) VALUES (:linkId, :source, :id)")
                .param("linkId", linkId).param(PARAM_SOURCE, origin.source()).param("id", origin.id()).update();
    }

    @Override
    public void forgetLinkOrigin(UUID linkId) {
        jdbcClient.sql("DELETE FROM peering_link_origin WHERE link_id = :id").param("id", linkId).update();
    }

    @Override
    public void recordItemOrigin(UUID itemId, ForeignOrigin origin) {
        jdbcClient.sql("INSERT INTO peering_item_origin (item_id, source, origin_item_id) VALUES (:itemId, :source, :id)")
                .param(PARAM_ITEM_ID, itemId)
                .param(PARAM_SOURCE, origin.source())
                .param("id", origin.id())
                .update();
    }

    @Override
    public void forgetItemOrigin(UUID itemId) {
        jdbcClient.sql("DELETE FROM peering_item_origin WHERE item_id = :itemId")
                .param(PARAM_ITEM_ID, itemId)
                .update();
    }
}

/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package org.ntrloc.graph.inventory.item.conformance;

import org.ntrloc.graph.inventory.item.ledger.Conformance;
import org.springframework.jdbc.core.RowCallbackHandler;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.lang.Nullable;
import org.springframework.stereotype.Component;

import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

/**
 * Each item's current structural revision, and its cardinality revision per perspective. Written as writes post, and by
 * promotion. A perspective with no cardinality revision hasn't been judged yet (one added to a type with items).
 */
@Component
public class ConformanceRegister {

    private static final String COL_STRUCTURAL_REVISION = "structural_revision";
    private static final String REVISION = "revision";
    private static final String JUDGED_AT = "judgedAt";
    private static final String AFTER = "after";
    private static final String COL_JUDGED_AT = "judged_at";
    private static final String TYPE = "type";
    private static final String LIMIT = "limit";
    private static final String ITEM_ID = "itemId";
    private static final String PERSPECTIVE = "perspective";

    private final JdbcClient jdbcClient;

    /**
     * Creates the register.
     *
     * @param jdbcClient runs the SQL
     */
    public ConformanceRegister(JdbcClient jdbcClient) {
        this.jdbcClient = jdbcClient;
    }

    /**
     * An item's conformance.
     *
     * @param itemId the item
     * @return its conformance, or empty if it has none
     */
    public Optional<Conformance> current(UUID itemId) {
        return jdbcClient.sql("SELECT structural_revision, judged_at FROM register_item_conformance WHERE item_id = :itemId")
                .param(ITEM_ID, itemId)
                .query((rs, _) -> new Conformance(rs.getInt(COL_STRUCTURAL_REVISION), rs.getLong(COL_JUDGED_AT)))
                .optional();
    }

    /**
     * As current, holding the row until the transaction ends: a posting and a promotion never interleave on one item.
     *
     * @param itemId the item
     * @return its conformance, or empty if it has none
     */
    public Optional<Conformance> lock(UUID itemId) {
        return jdbcClient.sql("SELECT structural_revision, judged_at FROM register_item_conformance WHERE item_id = :itemId FOR UPDATE")
                .param(ITEM_ID, itemId)
                .query((rs, _) -> new Conformance(rs.getInt(COL_STRUCTURAL_REVISION), rs.getLong(COL_JUDGED_AT)))
                .optional();
    }

    /**
     * Sets an item's conformance.
     *
     * @param itemId the item
     * @param itemTypeId its type
     * @param conformance its conformance
     */
    public void put(UUID itemId, UUID itemTypeId, Conformance conformance) {
        jdbcClient.sql("""
                INSERT INTO register_item_conformance (item_id, item_type_id, structural_revision, judged_at)
                VALUES (:itemId, :itemTypeId, :revision, :judgedAt)
                ON CONFLICT (item_id) DO UPDATE SET structural_revision = EXCLUDED.structural_revision, judged_at = EXCLUDED.judged_at
                """)
                .param(ITEM_ID, itemId).param("itemTypeId", itemTypeId)
                .param(REVISION, conformance.revision()).param(JUDGED_AT, conformance.judgedAt())
                .update();
    }

    /**
     * An item behind its type's latest revision.
     *
     * @param itemId the item
     * @param revision its revision
     */
    public record Behind(UUID itemId, int revision) {}

    /**
     * Up to {@code limit} of the type's items below {@code revision}, after {@code afterItemId} (from the first when null) in item id
     * order, held until the transaction ends. Values read after this, in a new statement, are those the item's latest
     * write committed: a write posts its data and its conformance in one transaction, holding this row.
     *
     * @param itemTypeId the item type
     * @param revision the revision
     * @param afterItemId the last item seen; null from the first
     * @param limit at most this many
     * @return the items
     */
    public List<Behind> lockBehind(UUID itemTypeId, int revision, @Nullable UUID afterItemId, int limit) {
        return jdbcClient.sql("""
                SELECT item_id, structural_revision FROM register_item_conformance
                WHERE item_type_id = :type AND structural_revision < :revision AND (CAST(:after AS UUID) IS NULL OR item_id > :after)
                ORDER BY item_id LIMIT :limit FOR UPDATE
                """).param(TYPE, itemTypeId).param(REVISION, revision).param(AFTER, afterItemId).param(LIMIT, limit)
                .query((rs, _) -> new Behind(rs.getObject("item_id", UUID.class), rs.getInt(COL_STRUCTURAL_REVISION)))
                .list();
    }

    /**
     * Moves these items to {@code revision}, judged against schema revision {@code judgedAt}.
     *
     * @param itemIds the items
     * @param revision the revision
     * @param judgedAt the schema revision
     */
    public void promote(Collection<UUID> itemIds, int revision, long judgedAt) {
        if (itemIds.isEmpty()) return;
        jdbcClient.sql("UPDATE register_item_conformance SET structural_revision = :revision, judged_at = :judgedAt WHERE item_id = ANY(:ids)")
                .param(REVISION, revision).param(JUDGED_AT, judgedAt).param("ids", itemIds.toArray(UUID[]::new))
                .update();
    }

    /**
     * How many of the type's items are below {@code revision}, after {@code afterItemId} when given.
     *
     * @param itemTypeId the item type
     * @param revision the revision
     * @param afterItemId the last item seen; null from the first
     * @return how many
     */
    public long countBehind(UUID itemTypeId, int revision, @Nullable UUID afterItemId) {
        return jdbcClient.sql("""
                SELECT COUNT(*) FROM register_item_conformance
                WHERE item_type_id = :type AND structural_revision < :revision AND (CAST(:after AS UUID) IS NULL OR item_id > :after)
                """).param(TYPE, itemTypeId).param(REVISION, revision).param(AFTER, afterItemId)
                .query(Long.class).single();
    }

    /**
     * Where an item stands on one perspective's link counts: its cardinality revision and the latest.
     *
     * @param revision its cardinality revision
     * @param latest the latest
     */
    public record CardinalityStanding(int revision, int latest) {}

    /**
     * An item's revision and its type's latest, read together, with the perspectives on which it's behind the latest
     * cardinality revision (one not yet judged isn't counted), and its cardinality revision on each judged perspective.
     *
     * @param itemTypeId its type
     * @param revision its structural revision
     * @param latest its type's latest
     * @param cardinalityBehind the perspectives it's behind on, by perspective id
     * @param cardinality its cardinality revision on each judged perspective, by perspective id
     */
    public record Standing(UUID itemTypeId, int revision, int latest, Map<UUID, CardinalityStanding> cardinalityBehind,
                           Map<UUID, Integer> cardinality) {}

    /**
     * Where an item stands.
     *
     * @param itemId the item
     * @return its standing, or empty if it has no conformance
     */
    public Optional<Standing> standing(UUID itemId) {
        return jdbcClient.sql("""
                SELECT c.item_type_id, c.structural_revision,
                       (SELECT MAX(r.revision) FROM schema_structural_revision r WHERE r.item_type_id = c.item_type_id) AS latest,
                       (SELECT string_agg(e.key || ':' || e.value || ':' || l.latest, ',')
                        FROM jsonb_each_text(c.cardinality) e
                        CROSS JOIN LATERAL (SELECT MAX(cr.revision) AS latest FROM schema_cardinality_revision cr
                                            WHERE cr.perspective_id = CAST(e.key AS UUID)) l
                        WHERE CAST(e.value AS INT) < l.latest) AS cardinality_behind,
                       (SELECT string_agg(e.key || ':' || e.value, ',') FROM jsonb_each_text(c.cardinality) e) AS cardinality
                FROM register_item_conformance c WHERE c.item_id = :itemId
                """).param(ITEM_ID, itemId)
                .query((rs, _) -> new Standing(rs.getObject("item_type_id", UUID.class), rs.getInt(COL_STRUCTURAL_REVISION), rs.getInt("latest"),
                        cardinalityBehind(rs.getString("cardinality_behind")), cardinalityOf(rs.getString("cardinality"))))
                .optional();
    }

    /** "perspective:revision", comma-separated. */
    private static Map<UUID, Integer> cardinalityOf(@Nullable String encoded) {
        Map<UUID, Integer> cardinality = new HashMap<>();
        if (encoded == null) return cardinality;
        for (String entry : encoded.split(",")) {
            String[] parts = entry.split(":");
            cardinality.put(UUID.fromString(parts[0]), Integer.parseInt(parts[1]));
        }
        return cardinality;
    }

    /** "perspective:revision:latest", comma-separated. */
    private static Map<UUID, CardinalityStanding> cardinalityBehind(@Nullable String encoded) {
        Map<UUID, CardinalityStanding> behind = new HashMap<>();
        if (encoded == null) return behind;
        for (String entry : encoded.split(",")) {
            String[] parts = entry.split(":");
            behind.put(UUID.fromString(parts[0]), new CardinalityStanding(Integer.parseInt(parts[1]), Integer.parseInt(parts[2])));
        }
        return behind;
    }

    /**
     * How many of the type's items are at each cardinality revision of the perspective; 0: not judged yet.
     *
     * @param itemTypeId the item type
     * @param perspectiveId the perspective
     * @return the counts, by cardinality revision
     */
    public Map<Integer, Long> countsByCardinalityRevision(UUID itemTypeId, UUID perspectiveId) {
        Map<Integer, Long> counts = new java.util.TreeMap<>();
        jdbcClient.sql("""
                SELECT COALESCE(CAST(cardinality ->> :perspective AS INT), 0) AS revision, COUNT(*) AS items FROM register_item_conformance
                WHERE item_type_id = :type GROUP BY 1
                """).param(PERSPECTIVE, perspectiveId.toString()).param(TYPE, itemTypeId)
                .query((RowCallbackHandler) rs -> counts.put(rs.getInt(REVISION), rs.getLong("items")));
        return counts;
    }

    /**
     * Each of the type's revisions that has items, with how many.
     *
     * @param itemTypeId the item type
     * @return the counts, by revision
     */
    public java.util.Map<Integer, Long> countsByRevision(UUID itemTypeId) {
        java.util.Map<Integer, Long> counts = new java.util.TreeMap<>();
        jdbcClient.sql("""
                SELECT structural_revision, COUNT(*) AS items FROM register_item_conformance WHERE item_type_id = :type
                GROUP BY structural_revision
                """).param(TYPE, itemTypeId)
                .query((org.springframework.jdbc.core.RowCallbackHandler) rs -> counts.put(rs.getInt(COL_STRUCTURAL_REVISION), rs.getLong("items")));
        return counts;
    }

    /**
     * The item's cardinality revisions, by perspective id.
     *
     * @param itemId the item
     * @return the revisions
     */
    public Map<UUID, Integer> cardinality(UUID itemId) {
        return cardinalitySql("SELECT key, value FROM register_item_conformance, jsonb_each_text(cardinality) WHERE item_id = :itemId", itemId);
    }

    /**
     * As cardinality, holding the row until the transaction ends.
     *
     * @param itemId the item
     * @return the revisions
     */
    public Map<UUID, Integer> lockCardinality(UUID itemId) {
        jdbcClient.sql("SELECT 1 FROM register_item_conformance WHERE item_id = :itemId FOR UPDATE").param(ITEM_ID, itemId).query(Integer.class).optional();
        return cardinality(itemId);
    }

    private Map<UUID, Integer> cardinalitySql(String sql, UUID itemId) {
        Map<UUID, Integer> revisions = new HashMap<>();
        jdbcClient.sql(sql).param(ITEM_ID, itemId)
                .query((RowCallbackHandler) rs -> revisions.put(UUID.fromString(rs.getString("key")), Integer.parseInt(rs.getString("value"))));
        return revisions;
    }

    /**
     * Sets these perspectives' cardinality revisions, leaving the others; judged against {@code judgedAt} (never moved back).
     *
     * @param itemId the item
     * @param revisions the revisions, by perspective id
     * @param judgedAt the schema revision
     */
    public void putCardinality(UUID itemId, Map<UUID, Integer> revisions, long judgedAt) {
        if (revisions.isEmpty()) return;
        List<UUID> perspectives = List.copyOf(revisions.keySet());
        jdbcClient.sql("""
                UPDATE register_item_conformance
                SET cardinality = cardinality || (SELECT jsonb_object_agg(p, r) FROM unnest(:perspectives, :revisions) AS t(p, r)),
                    judged_at = GREATEST(judged_at, :judgedAt)
                WHERE item_id = :itemId
                """).param(ITEM_ID, itemId)
                .param("perspectives", perspectives.stream().map(UUID::toString).toArray(String[]::new))
                .param("revisions", perspectives.stream().map(revisions::get).toArray(Integer[]::new))
                .param(JUDGED_AT, judgedAt)
                .update();
    }

    /**
     * Up to {@code limit} items of these types whose cardinality revision on the perspective is below {@code revision} (or not yet
     * judged), after {@code afterItemId} in item id order, held until the transaction ends. revision 0: not yet judged.
     *
     * @param perspectiveId the perspective
     * @param itemTypeIds the item types
     * @param revision the revision
     * @param afterItemId the last item seen; null from the first
     * @param limit at most this many
     * @return the items
     */
    public List<Behind> lockBehindOn(UUID perspectiveId, Collection<UUID> itemTypeIds, int revision, @Nullable UUID afterItemId, int limit) {
        return jdbcClient.sql("""
                SELECT item_id, COALESCE(CAST(cardinality ->> :perspective AS INT), 0) AS revision FROM register_item_conformance
                WHERE item_type_id = ANY(:types) AND COALESCE(CAST(cardinality ->> :perspective AS INT), 0) < :revision
                  AND (CAST(:after AS UUID) IS NULL OR item_id > :after)
                ORDER BY item_id LIMIT :limit FOR UPDATE
                """).param(PERSPECTIVE, perspectiveId.toString()).param("types", itemTypeIds.toArray(UUID[]::new))
                .param(REVISION, revision).param(AFTER, afterItemId).param(LIMIT, limit)
                .query((rs, _) -> new Behind(rs.getObject("item_id", UUID.class), rs.getInt(REVISION)))
                .list();
    }

    /**
     * Moves these items to {@code revision} on the perspective, judged against schema revision {@code judgedAt}.
     *
     * @param perspectiveId the perspective
     * @param itemIds the items
     * @param revision the revision
     * @param judgedAt the schema revision
     */
    public void promoteOn(UUID perspectiveId, Collection<UUID> itemIds, int revision, long judgedAt) {
        if (itemIds.isEmpty()) return;
        jdbcClient.sql("""
                UPDATE register_item_conformance
                SET cardinality = cardinality || jsonb_build_object(CAST(:perspective AS TEXT), :revision), judged_at = GREATEST(judged_at, :judgedAt)
                WHERE item_id = ANY(:ids)
                """).param(PERSPECTIVE, perspectiveId.toString()).param(REVISION, revision).param(JUDGED_AT, judgedAt)
                .param("ids", itemIds.toArray(UUID[]::new)).update();
    }

    /**
     * How many items of these types are below {@code revision} on the perspective (or not yet judged).
     *
     * @param perspectiveId the perspective
     * @param itemTypeIds the item types
     * @param revision the revision
     * @return how many
     */
    public long countBehindOn(UUID perspectiveId, Collection<UUID> itemTypeIds, int revision) {
        return jdbcClient.sql("""
                SELECT COUNT(*) FROM register_item_conformance
                WHERE item_type_id = ANY(:types) AND COALESCE(CAST(cardinality ->> :perspective AS INT), 0) < :revision
                """).param(PERSPECTIVE, perspectiveId.toString()).param("types", itemTypeIds.toArray(UUID[]::new))
                .param(REVISION, revision).query(Long.class).single();
    }

    /**
     * Returns the item's type, if it had a row.
     *
     * @param itemId the item
     * @return its type, or empty
     */
    public Optional<UUID> delete(UUID itemId) {
        return jdbcClient.sql("DELETE FROM register_item_conformance WHERE item_id = :itemId RETURNING item_type_id").param(ITEM_ID, itemId)
                .query(UUID.class).optional();
    }
}

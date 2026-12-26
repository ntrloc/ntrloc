/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package org.ntrloc.graph.inventory.item.conformance;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.lang.Nullable;
import org.springframework.stereotype.Component;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/** Cardinality promotion passes (table cardinality_promotion): written only by CardinalityPromotions. */
@Component
public class CardinalityPromotionStore {

    /**
     * A pass as a worker sees it.
     *
     * @param perspectiveId the perspective
     * @param toRevision the cardinality revision items are moved to
     * @param afterItemId the last item checked; null from the first
     */
    public record Cursor(UUID perspectiveId, int toRevision, @Nullable UUID afterItemId) {}

    /**
     * A pass as admins see it.
     *
     * @param perspectiveId the perspective
     * @param perspectiveName as the type or trait that declares it names it ("Product.contributors")
     * @param toRevision the cardinality revision items are moved to
     * @param itemsChecked how many have been checked
     * @param itemsLeft how many of those behind at the start are left
     * @param itemsPromoted how many have been moved
     * @param startedAt when the pass started
     * @param progressedAt when it last moved
     */
    public record Pass(UUID perspectiveId, String perspectiveName, int toRevision, long itemsChecked, long itemsLeft, long itemsPromoted,
                       OffsetDateTime startedAt, @Nullable OffsetDateTime progressedAt) {}

    private static final String PERSPECTIVE = "perspective";

    private final JdbcClient jdbcClient;

    /**
     * Creates the store.
     *
     * @param jdbcClient runs the SQL
     */
    public CardinalityPromotionStore(JdbcClient jdbcClient) {
        this.jdbcClient = jdbcClient;
    }

    /**
     * Starts a pass toward {@code toRevision} over {@code itemsBehind} items, or starts the perspective's pass again toward it.
     *
     * @param perspectiveId the perspective
     * @param toRevision the cardinality revision
     * @param itemsBehind how many items are behind it
     */
    public void start(UUID perspectiveId, int toRevision, long itemsBehind) {
        jdbcClient.sql("""
                INSERT INTO cardinality_promotion (perspective_id, to_revision, items_behind) VALUES (:perspective, :to, :behind)
                ON CONFLICT (perspective_id) DO UPDATE SET to_revision = EXCLUDED.to_revision, after_item_id = NULL,
                    items_behind = EXCLUDED.items_behind, items_checked = 0, items_promoted = 0, started_at = now(), progressed_at = NULL
                """).param(PERSPECTIVE, perspectiveId).param("to", toRevision).param("behind", itemsBehind).update();
    }

    /**
     * Locks the oldest pass no other worker holds, for the caller's transaction.
     *
     * @return its cursor, or empty when there's none
     */
    public Optional<Cursor> claimNext() {
        return jdbcClient.sql("""
                SELECT perspective_id, to_revision, after_item_id FROM cardinality_promotion
                ORDER BY started_at, perspective_id LIMIT 1 FOR UPDATE SKIP LOCKED
                """)
                .query((rs, _) -> new Cursor(rs.getObject("perspective_id", UUID.class), rs.getInt("to_revision"),
                        rs.getObject("after_item_id", UUID.class)))
                .optional();
    }

    /**
     * Records a batch checked.
     *
     * @param perspectiveId the perspective
     * @param afterItemId the last item checked
     * @param checked how many were checked
     * @param promoted how many were moved
     */
    public void advance(UUID perspectiveId, UUID afterItemId, int checked, int promoted) {
        jdbcClient.sql("""
                UPDATE cardinality_promotion SET after_item_id = :after, items_checked = items_checked + :checked,
                    items_promoted = items_promoted + :promoted, progressed_at = now()
                WHERE perspective_id = :perspective
                """).param(PERSPECTIVE, perspectiveId).param("after", afterItemId).param("checked", checked).param("promoted", promoted).update();
    }

    /**
     * Ends the perspective's pass.
     *
     * @param perspectiveId the perspective
     */
    public void finish(UUID perspectiveId) {
        jdbcClient.sql("DELETE FROM cardinality_promotion WHERE perspective_id = :perspective").param(PERSPECTIVE, perspectiveId).update();
    }

    /**
     * Every pass under way.
     *
     * @return the passes
     */
    public List<Pass> passes() {
        return jdbcClient.sql("""
                SELECT p.perspective_id, p.to_revision, p.items_behind, p.items_checked, p.items_promoted, p.started_at, p.progressed_at,
                       COALESCE(i.name, t.name) || '.' || sp.name AS perspective_name
                FROM cardinality_promotion p
                JOIN schema_item_item_link_perspective sp ON sp.id = p.perspective_id
                LEFT JOIN schema_item i ON i.id = sp.entity_id LEFT JOIN schema_trait t ON t.id = sp.entity_id
                ORDER BY p.started_at, p.perspective_id
                """)
                .query((rs, _) -> new Pass(rs.getObject("perspective_id", UUID.class), rs.getString("perspective_name"), rs.getInt("to_revision"),
                        rs.getLong("items_checked"), Math.max(0, rs.getLong("items_behind") - rs.getLong("items_checked")), rs.getLong("items_promoted"),
                        rs.getObject("started_at", OffsetDateTime.class), rs.getObject("progressed_at", OffsetDateTime.class)))
                .list();
    }
}

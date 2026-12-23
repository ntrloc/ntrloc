/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package org.ntrloc.graph.configuration.access.category;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.lang.Nullable;
import org.springframework.stereotype.Repository;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

// The cursors of live's category recalculations, and the items they couldn't do (category_recalculation*).
@Repository
public class CategoryRecalculationStore {

    private static final String COL_ITEM_TYPE_ID = "item_type_id";
    private static final String REASON = "reason";

    /** A pass as a worker sees it. */
    public record Cursor(UUID itemTypeId, @Nullable UUID afterItemId, @Nullable UUID requestedBy) {}

    /** A pass as admins see it. itemsLeft is counted now. */
    public record Pass(UUID itemTypeId, String itemTypeName, long itemsTotal, long itemsDone, long itemsLeft, long itemsChanged,
                       @Nullable String requestedBy, OffsetDateTime startedAt, @Nullable OffsetDateTime progressedAt,
                       @Nullable String stoppedReason, long failures) {}

    public record Failure(UUID itemTypeId, String itemTypeName, UUID itemId, String reason, OffsetDateTime failedAt) {}

    private final JdbcClient jdbcClient;

    public CategoryRecalculationStore(JdbcClient jdbcClient) {
        this.jdbcClient = jdbcClient;
    }

    /** Starts the type's pass from its first item, replacing any pass under way, and clears its failures. */
    public void start(UUID itemTypeId, UUID requestedBy) {
        jdbcClient.sql("DELETE FROM category_recalculation_failure WHERE item_type_id = :type").param("type", itemTypeId).update();
        jdbcClient.sql("""
                INSERT INTO category_recalculation (item_type_id, items_total, requested_by)
                VALUES (:type, (SELECT COUNT(*) FROM register_item WHERE item_type_id = :type AND state = 'COMMITTED'), :by)
                ON CONFLICT (item_type_id) DO UPDATE SET after_item_id = NULL, items_total = EXCLUDED.items_total, items_done = 0,
                    items_changed = 0, requested_by = EXCLUDED.requested_by, started_at = now(), progressed_at = NULL, stopped_reason = NULL
                """).param("type", itemTypeId).param("by", requestedBy).update();
    }

    /** Locks the oldest pass no other worker holds, for the caller's transaction. */
    public Optional<Cursor> claimNext() {
        return jdbcClient.sql("""
                SELECT item_type_id, after_item_id, requested_by FROM category_recalculation
                WHERE stopped_reason IS NULL ORDER BY started_at, item_type_id LIMIT 1 FOR UPDATE SKIP LOCKED
                """)
                .query((rs, _) -> new Cursor(rs.getObject(COL_ITEM_TYPE_ID, UUID.class), rs.getObject("after_item_id", UUID.class),
                        rs.getObject("requested_by", UUID.class)))
                .optional();
    }

    /** Up to `limit` of the type's items after `afterItemId` (from the first when null), in item id order. */
    public List<UUID> itemsAfter(UUID itemTypeId, @Nullable UUID afterItemId, int limit) {
        return jdbcClient.sql("""
                SELECT item_id FROM register_item
                WHERE item_type_id = :type AND state = 'COMMITTED' AND (CAST(:after AS UUID) IS NULL OR item_id > :after)
                ORDER BY item_id LIMIT :limit
                """).param("type", itemTypeId).param("after", afterItemId).param("limit", limit).query(UUID.class).list();
    }

    public void advance(UUID itemTypeId, UUID afterItemId, int done, int changed) {
        jdbcClient.sql("""
                UPDATE category_recalculation SET after_item_id = :after, items_done = items_done + :done,
                    items_changed = items_changed + :changed, progressed_at = now()
                WHERE item_type_id = :type
                """).param("type", itemTypeId).param("after", afterItemId).param("done", done).param("changed", changed).update();
    }

    public void finish(UUID itemTypeId) {
        jdbcClient.sql("DELETE FROM category_recalculation WHERE item_type_id = :type").param("type", itemTypeId).update();
    }

    public void stop(UUID itemTypeId, String reason) {
        jdbcClient.sql("UPDATE category_recalculation SET stopped_reason = :reason WHERE item_type_id = :type")
                .param("type", itemTypeId).param(REASON, reason).update();
    }

    public void recordFailure(UUID itemTypeId, UUID itemId, String reason) {
        jdbcClient.sql("""
                INSERT INTO category_recalculation_failure (item_type_id, item_id, reason) VALUES (:type, :item, :reason)
                ON CONFLICT (item_type_id, item_id) DO UPDATE SET reason = EXCLUDED.reason, failed_at = now()
                """).param("type", itemTypeId).param("item", itemId).param(REASON, reason).update();
    }

    public List<Pass> passes() {
        return jdbcClient.sql("""
                SELECT r.item_type_id, t.name AS item_type_name, r.items_total, r.items_done, r.items_changed, u.display_name,
                       r.started_at, r.progressed_at, r.stopped_reason,
                       (SELECT COUNT(*) FROM register_item ri WHERE ri.item_type_id = r.item_type_id AND ri.state = 'COMMITTED'
                            AND (r.after_item_id IS NULL OR ri.item_id > r.after_item_id)) AS items_left,
                       (SELECT COUNT(*) FROM category_recalculation_failure f WHERE f.item_type_id = r.item_type_id) AS failures
                FROM category_recalculation r
                JOIN schema_item t ON t.id = r.item_type_id
                LEFT JOIN security_user u ON u.id = r.requested_by
                ORDER BY r.started_at, t.name
                """)
                .query((rs, _) -> new Pass(rs.getObject(COL_ITEM_TYPE_ID, UUID.class), rs.getString("item_type_name"), rs.getLong("items_total"),
                        rs.getLong("items_done"), rs.getLong("items_left"), rs.getLong("items_changed"), rs.getString("display_name"),
                        rs.getObject("started_at", OffsetDateTime.class), rs.getObject("progressed_at", OffsetDateTime.class),
                        rs.getString("stopped_reason"), rs.getLong("failures")))
                .list();
    }

    public List<Failure> failures() {
        return jdbcClient.sql("""
                SELECT f.item_type_id, t.name AS item_type_name, f.item_id, f.reason, f.failed_at
                FROM category_recalculation_failure f JOIN schema_item t ON t.id = f.item_type_id
                ORDER BY f.failed_at DESC LIMIT 100
                """)
                .query((rs, _) -> new Failure(rs.getObject(COL_ITEM_TYPE_ID, UUID.class), rs.getString("item_type_name"),
                        rs.getObject("item_id", UUID.class), rs.getString(REASON), rs.getObject("failed_at", OffsetDateTime.class)))
                .list();
    }
}

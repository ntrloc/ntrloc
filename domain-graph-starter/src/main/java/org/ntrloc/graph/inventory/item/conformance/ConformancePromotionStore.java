/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package org.ntrloc.graph.inventory.item.conformance;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.lang.Nullable;
import org.springframework.stereotype.Repository;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

// The cursors of promotion passes (conformance_promotion; docs/ntrloc-schema-evolution-plan.md step 2.4).
@Repository
public class ConformancePromotionStore {

    private static final String TYPE = "type";

    /** A pass as a worker sees it. */
    public record Cursor(UUID itemTypeId, int toRevision, @Nullable UUID afterItemId) {}

    /** A pass as admins see it. itemsLeft is counted now. */
    public record Pass(UUID itemTypeId, String itemTypeName, int toRevision, long itemsChecked, long itemsLeft, long itemsPromoted,
                       OffsetDateTime startedAt, @Nullable OffsetDateTime progressedAt) {}

    private final JdbcClient jdbcClient;

    public ConformancePromotionStore(JdbcClient jdbcClient) {
        this.jdbcClient = jdbcClient;
    }

    /** Starts the type's pass toward `toRevision` from its first item, replacing any pass under way. */
    public void start(UUID itemTypeId, int toRevision) {
        jdbcClient.sql("""
                INSERT INTO conformance_promotion (item_type_id, to_revision, items_behind)
                VALUES (:type, :to, (SELECT COUNT(*) FROM register_item_conformance WHERE item_type_id = :type AND structural_revision < :to))
                ON CONFLICT (item_type_id) DO UPDATE SET to_revision = EXCLUDED.to_revision, after_item_id = NULL,
                    items_behind = EXCLUDED.items_behind, items_checked = 0, items_promoted = 0, started_at = now(), progressed_at = NULL
                """).param(TYPE, itemTypeId).param("to", toRevision).update();
    }

    /** Locks the oldest pass no other worker holds, for the caller's transaction. */
    public Optional<Cursor> claimNext() {
        return jdbcClient.sql("""
                SELECT item_type_id, to_revision, after_item_id FROM conformance_promotion
                ORDER BY started_at, item_type_id LIMIT 1 FOR UPDATE SKIP LOCKED
                """)
                .query((rs, _) -> new Cursor(rs.getObject("item_type_id", UUID.class), rs.getInt("to_revision"),
                        rs.getObject("after_item_id", UUID.class)))
                .optional();
    }

    public void advance(UUID itemTypeId, UUID afterItemId, int checked, int promoted) {
        jdbcClient.sql("""
                UPDATE conformance_promotion SET after_item_id = :after, items_checked = items_checked + :checked,
                    items_promoted = items_promoted + :promoted, progressed_at = now()
                WHERE item_type_id = :type
                """).param(TYPE, itemTypeId).param("after", afterItemId).param("checked", checked).param("promoted", promoted).update();
    }

    public void finish(UUID itemTypeId) {
        jdbcClient.sql("DELETE FROM conformance_promotion WHERE item_type_id = :type").param(TYPE, itemTypeId).update();
    }

    public List<Pass> passes() {
        return jdbcClient.sql("""
                SELECT p.item_type_id, t.name AS item_type_name, p.to_revision, p.items_checked, p.items_promoted, p.started_at, p.progressed_at,
                       (SELECT COUNT(*) FROM register_item_conformance c WHERE c.item_type_id = p.item_type_id
                            AND c.structural_revision < p.to_revision AND (p.after_item_id IS NULL OR c.item_id > p.after_item_id)) AS items_left
                FROM conformance_promotion p JOIN schema_item t ON t.id = p.item_type_id
                ORDER BY p.started_at, t.name
                """)
                .query((rs, _) -> new Pass(rs.getObject("item_type_id", UUID.class), rs.getString("item_type_name"), rs.getInt("to_revision"),
                        rs.getLong("items_checked"), rs.getLong("items_left"), rs.getLong("items_promoted"),
                        rs.getObject("started_at", OffsetDateTime.class), rs.getObject("progressed_at", OffsetDateTime.class)))
                .list();
    }
}

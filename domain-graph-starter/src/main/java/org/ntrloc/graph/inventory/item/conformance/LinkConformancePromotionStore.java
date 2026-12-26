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

/** Link promotion passes (table item_item_link_conformance_promotion): written only by LinkConformancePromotions. */
@Component
public class LinkConformancePromotionStore {

    /**
     * A pass as a worker sees it.
     *
     * @param linkTypeId the link type
     * @param toRevision the revision links are moved to
     * @param afterLinkId the last link checked; null from the first
     */
    public record Cursor(UUID linkTypeId, int toRevision, @Nullable UUID afterLinkId) {}

    /**
     * A pass as admins see it.
     *
     * @param linkTypeId the link type
     * @param linkTypeName its perspectives, as each end's item type names it ("Product.contributors /
     *     Contributor.products")
     * @param toRevision the revision links are moved to
     * @param linksChecked how many have been checked
     * @param linksLeft how many are left
     * @param linksPromoted how many have been moved
     * @param startedAt when the pass started
     * @param progressedAt when it last moved
     */
    public record Pass(UUID linkTypeId, String linkTypeName, int toRevision, long linksChecked, long linksLeft, long linksPromoted,
                       OffsetDateTime startedAt, @Nullable OffsetDateTime progressedAt) {}

    private static final String TYPE = "type";

    private final JdbcClient jdbcClient;

    /**
     * Creates the store.
     *
     * @param jdbcClient runs the SQL
     */
    public LinkConformancePromotionStore(JdbcClient jdbcClient) {
        this.jdbcClient = jdbcClient;
    }

    /**
     * Starts a pass toward {@code toRevision}, or starts the type's pass again toward it.
     *
     * @param linkTypeId the link type
     * @param toRevision the revision
     */
    public void start(UUID linkTypeId, int toRevision) {
        jdbcClient.sql("""
                INSERT INTO item_item_link_conformance_promotion (link_type_id, to_revision, links_behind)
                VALUES (:type, :to, (SELECT COUNT(*) FROM register_item_item_link_conformance WHERE link_type_id = :type AND revision < :to))
                ON CONFLICT (link_type_id) DO UPDATE SET to_revision = EXCLUDED.to_revision, after_link_id = NULL,
                    links_behind = EXCLUDED.links_behind, links_checked = 0, links_promoted = 0, started_at = now(), progressed_at = NULL
                """).param(TYPE, linkTypeId).param("to", toRevision).update();
    }

    /**
     * Locks the oldest pass no other worker holds, for the caller's transaction.
     *
     * @return its cursor, or empty when there's none
     */
    public Optional<Cursor> claimNext() {
        return jdbcClient.sql("""
                SELECT link_type_id, to_revision, after_link_id FROM item_item_link_conformance_promotion
                ORDER BY started_at, link_type_id LIMIT 1 FOR UPDATE SKIP LOCKED
                """)
                .query((rs, _) -> new Cursor(rs.getObject("link_type_id", UUID.class), rs.getInt("to_revision"),
                        rs.getObject("after_link_id", UUID.class)))
                .optional();
    }

    /**
     * Records a batch checked.
     *
     * @param linkTypeId the link type
     * @param afterLinkId the last link checked
     * @param checked how many were checked
     * @param promoted how many were moved
     */
    public void advance(UUID linkTypeId, UUID afterLinkId, int checked, int promoted) {
        jdbcClient.sql("""
                UPDATE item_item_link_conformance_promotion SET after_link_id = :after, links_checked = links_checked + :checked,
                    links_promoted = links_promoted + :promoted, progressed_at = now()
                WHERE link_type_id = :type
                """).param(TYPE, linkTypeId).param("after", afterLinkId).param("checked", checked).param("promoted", promoted).update();
    }

    /**
     * Ends the type's pass.
     *
     * @param linkTypeId the link type
     */
    public void finish(UUID linkTypeId) {
        jdbcClient.sql("DELETE FROM item_item_link_conformance_promotion WHERE link_type_id = :type").param(TYPE, linkTypeId).update();
    }

    /**
     * Every pass under way.
     *
     * @return the passes
     */
    public List<Pass> passes() {
        return jdbcClient.sql("""
                SELECT p.link_type_id, p.to_revision, p.links_checked, p.links_promoted, p.started_at, p.progressed_at,
                       (SELECT string_agg(COALESCE(i.name, t.name) || '.' || sp.name, ' / ' ORDER BY COALESCE(i.name, t.name), sp.name)
                        FROM schema_item_item_link_perspective sp
                        LEFT JOIN schema_item i ON i.id = sp.entity_id LEFT JOIN schema_trait t ON t.id = sp.entity_id
                        WHERE sp.link_definition_id = p.link_type_id) AS link_type_name,
                       (SELECT COUNT(*) FROM register_item_item_link_conformance c WHERE c.link_type_id = p.link_type_id
                            AND c.revision < p.to_revision AND (p.after_link_id IS NULL OR c.link_id > p.after_link_id)) AS links_left
                FROM item_item_link_conformance_promotion p
                ORDER BY p.started_at, p.link_type_id
                """)
                .query((rs, _) -> new Pass(rs.getObject("link_type_id", UUID.class), rs.getString("link_type_name"), rs.getInt("to_revision"),
                        rs.getLong("links_checked"), rs.getLong("links_left"), rs.getLong("links_promoted"),
                        rs.getObject("started_at", OffsetDateTime.class), rs.getObject("progressed_at", OffsetDateTime.class)))
                .list();
    }
}

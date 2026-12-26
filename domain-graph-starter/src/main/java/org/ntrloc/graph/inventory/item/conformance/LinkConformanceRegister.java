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
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.TreeMap;
import java.util.UUID;

/**
 * Each link's current revision of its link type. Written as link writes post, and by promotion; kept as
 * ConformanceRegister keeps items'.
 */
@Component
public class LinkConformanceRegister {

    private static final String REVISION = "revision";
    private static final String JUDGED_AT = "judgedAt";
    private static final String COL_JUDGED_AT = "judged_at";
    private static final String LINK_ID = "linkId";

    private final JdbcClient jdbcClient;

    /**
     * Creates the register.
     *
     * @param jdbcClient runs the SQL
     */
    public LinkConformanceRegister(JdbcClient jdbcClient) {
        this.jdbcClient = jdbcClient;
    }

    /**
     * A link's conformance.
     *
     * @param linkId the link
     * @return its conformance, or empty if it has none
     */
    public Optional<Conformance> current(UUID linkId) {
        return jdbcClient.sql("SELECT revision, judged_at FROM register_item_item_link_conformance WHERE link_id = :linkId")
                .param(LINK_ID, linkId)
                .query((rs, _) -> new Conformance(rs.getInt(REVISION), rs.getLong(COL_JUDGED_AT)))
                .optional();
    }

    /**
     * As current, holding the row until the transaction ends: a posting and a promotion never interleave on one link.
     *
     * @param linkId the link
     * @return its conformance, or empty if it has none
     */
    public Optional<Conformance> lock(UUID linkId) {
        return jdbcClient.sql("SELECT revision, judged_at FROM register_item_item_link_conformance WHERE link_id = :linkId FOR UPDATE")
                .param(LINK_ID, linkId)
                .query((rs, _) -> new Conformance(rs.getInt(REVISION), rs.getLong(COL_JUDGED_AT)))
                .optional();
    }

    /**
     * Sets a link's conformance.
     *
     * @param linkId the link
     * @param linkTypeId its type
     * @param conformance its conformance
     */
    public void put(UUID linkId, UUID linkTypeId, Conformance conformance) {
        jdbcClient.sql("""
                INSERT INTO register_item_item_link_conformance (link_id, link_type_id, revision, judged_at)
                VALUES (:linkId, :linkTypeId, :revision, :judgedAt)
                ON CONFLICT (link_id) DO UPDATE SET revision = EXCLUDED.revision, judged_at = EXCLUDED.judged_at
                """)
                .param(LINK_ID, linkId).param("linkTypeId", linkTypeId)
                .param(REVISION, conformance.revision()).param(JUDGED_AT, conformance.judgedAt())
                .update();
    }

    /**
     * A link behind its type's latest revision.
     *
     * @param linkId the link
     * @param revision its revision
     */
    public record Behind(UUID linkId, int revision) {}

    /**
     * As ConformanceRegister.lockBehind, for the type's links.
     *
     * @param linkTypeId the link type
     * @param revision the revision
     * @param afterLinkId the last link seen; null from the first
     * @param limit at most this many
     * @return the links
     */
    public List<Behind> lockBehind(UUID linkTypeId, int revision, @Nullable UUID afterLinkId, int limit) {
        return jdbcClient.sql("""
                SELECT link_id, revision FROM register_item_item_link_conformance
                WHERE link_type_id = :type AND revision < :revision AND (CAST(:after AS UUID) IS NULL OR link_id > :after)
                ORDER BY link_id LIMIT :limit FOR UPDATE
                """).param("type", linkTypeId).param(REVISION, revision).param("after", afterLinkId).param("limit", limit)
                .query((rs, _) -> new Behind(rs.getObject("link_id", UUID.class), rs.getInt(REVISION)))
                .list();
    }

    /**
     * Moves these links to {@code revision}, judged against schema revision {@code judgedAt}.
     *
     * @param linkIds the links
     * @param revision the revision
     * @param judgedAt the schema revision
     */
    public void promote(Collection<UUID> linkIds, int revision, long judgedAt) {
        if (linkIds.isEmpty()) return;
        jdbcClient.sql("UPDATE register_item_item_link_conformance SET revision = :revision, judged_at = :judgedAt WHERE link_id = ANY(:ids)")
                .param(REVISION, revision).param(JUDGED_AT, judgedAt).param("ids", linkIds.toArray(UUID[]::new))
                .update();
    }

    /**
     * Each of the link type's revisions that has links, with how many.
     *
     * @param linkTypeId the link type
     * @return the counts, by revision
     */
    public Map<Integer, Long> countsByRevision(UUID linkTypeId) {
        Map<Integer, Long> counts = new TreeMap<>();
        jdbcClient.sql("SELECT revision, COUNT(*) AS links FROM register_item_item_link_conformance WHERE link_type_id = :type GROUP BY revision")
                .param("type", linkTypeId)
                .query((RowCallbackHandler) rs -> counts.put(rs.getInt(REVISION), rs.getLong("links")));
        return counts;
    }

    /**
     * Returns the link's type, if it had a row.
     *
     * @param linkId the link
     * @return its type, or empty
     */
    public Optional<UUID> delete(UUID linkId) {
        return jdbcClient.sql("DELETE FROM register_item_item_link_conformance WHERE link_id = :linkId RETURNING link_type_id").param(LINK_ID, linkId)
                .query(UUID.class).optional();
    }
}

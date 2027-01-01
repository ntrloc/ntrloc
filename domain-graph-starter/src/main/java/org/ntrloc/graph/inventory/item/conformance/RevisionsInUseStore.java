/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package org.ntrloc.graph.inventory.item.conformance;

import org.springframework.jdbc.core.RowCallbackHandler;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;
import java.sql.Array;
import java.sql.SQLException;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

/**
 * The structural revisions in use per item type or link type, and the reads they're worked out from. Written only by
 * RevisionsInUseService.
 */
@Component
public class RevisionsInUseStore {

    private static final String OWNER = "owner";

    private final JdbcClient jdbcClient;

    /**
     * Creates the store.
     *
     * @param jdbcClient runs the SQL
     */
    public RevisionsInUseStore(JdbcClient jdbcClient) {
        this.jdbcClient = jdbcClient;
    }

    /**
     * The revisions in use for an owner.
     *
     * @param ownerId the item type or link type
     * @return its revisions, ascending, or empty
     */
    public Optional<List<Integer>> get(UUID ownerId) {
        return jdbcClient.sql("SELECT revisions FROM register_revisions_in_use WHERE owner_id = :owner").param(OWNER, ownerId)
                .query((rs, _) -> revisions(rs.getArray("revisions"))).optional();
    }

    /**
     * Every owner's revisions in use, by owner id.
     *
     * @return the revisions, by owner id
     */
    public Map<UUID, List<Integer>> all() {
        Map<UUID, List<Integer>> all = new HashMap<>();
        jdbcClient.sql("SELECT owner_id, revisions FROM register_revisions_in_use")
                .query((RowCallbackHandler) rs -> all.put(rs.getObject("owner_id", UUID.class), revisions(rs.getArray("revisions"))));
        return all;
    }

    /**
     * Writes the owner's revisions in use; true when they changed.
     *
     * @param ownerId the item type or link type
     * @param revisions the revisions, ascending
     * @return whether they changed
     */
    public boolean put(UUID ownerId, List<Integer> revisions) {
        return jdbcClient.sql("""
                INSERT INTO register_revisions_in_use (owner_id, revisions) VALUES (:owner, :revisions)
                ON CONFLICT (owner_id) DO UPDATE SET revisions = EXCLUDED.revisions
                WHERE register_revisions_in_use.revisions IS DISTINCT FROM EXCLUDED.revisions
                """)
                .param(OWNER, ownerId).param("revisions", revisions.toArray(Integer[]::new)).update() > 0;
    }

    /**
     * Serializes work on one owner's revisions and properties in use until the transaction ends.
     *
     * @param ownerId the item type or link type
     */
    public void lock(UUID ownerId) {
        jdbcClient.sql("SELECT pg_advisory_xact_lock(hashtextextended(CAST(:owner AS text), 5003))").param(OWNER, ownerId)
                .query((rs, _) -> 1).single();
    }

    /**
     * The structural revisions items of this type are at, ascending; a skip over the conformance index.
     *
     * @param itemTypeId the item type
     * @return the revisions
     */
    public List<Integer> itemRevisions(UUID itemTypeId) {
        return distinct("register_item_conformance", "item_type_id", "structural_revision", itemTypeId);
    }

    /**
     * The revisions links of this type are at, ascending.
     *
     * @param linkTypeId the link type
     * @return the revisions
     */
    public List<Integer> linkRevisions(UUID linkTypeId) {
        return distinct("register_item_item_link_conformance", "link_type_id", "revision", linkTypeId);
    }

    /** table and columns are this class's own. */
    private List<Integer> distinct(String table, String ownerColumn, String revisionColumn, UUID ownerId) {
        return jdbcClient.sql("""
                WITH RECURSIVE r(revision) AS (
                    SELECT min(%3$s) FROM %1$s WHERE %2$s = :owner
                    UNION ALL
                    SELECT (SELECT min(%3$s) FROM %1$s WHERE %2$s = :owner AND %3$s > r.revision) FROM r WHERE r.revision IS NOT NULL
                ) SELECT revision FROM r WHERE revision IS NOT NULL
                """.formatted(table, ownerColumn, revisionColumn)).param(OWNER, ownerId).query(Integer.class).list();
    }

    private static List<Integer> revisions(Array array) throws SQLException {
        return Arrays.asList((Integer[]) array.getArray());
    }
}

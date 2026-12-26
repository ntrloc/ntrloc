/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package org.ntrloc.graph.configuration.schema.revision;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.lang.Nullable;
import org.springframework.stereotype.Component;

import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

/** Perspectives' cardinality revisions (table schema_cardinality_revision). Written only by CardinalityRevisions. */
@Component
public class CardinalityRevisionStore {

    private static final String REVISION = "revision";
    private static final String SCHEMA_REVISION = "schemaRevision";

    /**
     * One revision of a perspective's cardinality. Existing items meet it whatever its settings.
     *
     * @param revision the revision
     * @param min the minimum
     * @param max the maximum; null for no limit
     * @param minOnCreate whether only new items need the minimum
     * @param maxGoingForward whether the maximum only stops links being added
     */
    public record Revision(int revision, int min, @Nullable Integer max, boolean minOnCreate, boolean maxGoingForward) {

        /**
         * A revision whose limits apply to every item.
         *
         * @param revision the revision
         * @param min the minimum
         * @param max the maximum; null for no limit
         */
        public Revision(int revision, int min, @Nullable Integer max) {
            this(revision, min, max, false, false);
        }

        /**
         * Whether an item with {@code count} links meets this revision.
         *
         * @param count the link count
         * @return whether it meets it
         */
        public boolean metBy(int count) {
            return (minOnCreate || count >= min) && (maxGoingForward || max == null || count <= max);
        }
    }

    private static Revision revision(java.sql.ResultSet rs) throws java.sql.SQLException {
        return new Revision(rs.getInt(REVISION), rs.getInt("min_cardinality"), rs.getObject("max_cardinality", Integer.class),
                rs.getBoolean("min_on_create"), rs.getBoolean("max_going_forward"));
    }

    private static final String PERSPECTIVE = "perspective";

    private final JdbcClient jdbcClient;

    /**
     * Creates the store.
     *
     * @param jdbcClient runs the SQL
     */
    public CardinalityRevisionStore(JdbcClient jdbcClient) {
        this.jdbcClient = jdbcClient;
    }

    /**
     * Each perspective's latest revision, by its id.
     *
     * @return the revisions, by perspective id
     */
    public Map<UUID, Revision> latest() {
        Map<UUID, Revision> latest = new HashMap<>();
        jdbcClient.sql("""
                SELECT DISTINCT ON (perspective_id) * FROM schema_cardinality_revision ORDER BY perspective_id, revision DESC
                """)
                .query((org.springframework.jdbc.core.RowCallbackHandler) rs -> latest.put(rs.getObject("perspective_id", UUID.class), revision(rs)));
        return latest;
    }

    /**
     * A perspective's revisions from {@code revision} on, oldest first.
     *
     * @param perspectiveId the perspective
     * @param revision the first revision
     * @return the revisions
     */
    public List<Revision> from(UUID perspectiveId, int revision) {
        return jdbcClient.sql("""
                SELECT * FROM schema_cardinality_revision
                WHERE perspective_id = :perspective AND revision >= :revision ORDER BY revision
                """).param(PERSPECTIVE, perspectiveId).param(REVISION, revision)
                .query((rs, _) -> revision(rs))
                .list();
    }

    /**
     * Each perspective's revisions, oldest first, by perspective id: one read for many.
     *
     * @param perspectiveIds the perspectives
     * @return the revisions, by perspective id
     */
    public java.util.Map<UUID, List<Revision>> all(java.util.Collection<UUID> perspectiveIds) {
        java.util.Map<UUID, List<Revision>> all = new java.util.HashMap<>();
        if (perspectiveIds.isEmpty()) return all;
        jdbcClient.sql("SELECT * FROM schema_cardinality_revision WHERE perspective_id IN (:perspectives) ORDER BY perspective_id, revision")
                .param("perspectives", perspectiveIds)
                .query((org.springframework.jdbc.core.RowCallbackHandler) rs -> all.computeIfAbsent(rs.getObject("perspective_id", UUID.class),
                        _ -> new java.util.ArrayList<>()).add(revision(rs)));
        return all;
    }

    /**
     * A perspective's latest revision.
     *
     * @param perspectiveId the perspective
     * @return the revision, or empty if it has none
     */
    public Optional<Revision> latest(UUID perspectiveId) {
        List<Revision> all = from(perspectiveId, 1);
        return all.isEmpty() ? Optional.empty() : Optional.of(all.getLast());
    }

    /**
     * Adds a perspective's next revision.
     *
     * @param perspectiveId the perspective
     * @param schemaRevision the schema revision it's part of
     * @param revision the revision
     */
    public void insert(UUID perspectiveId, long schemaRevision, Revision revision) {
        jdbcClient.sql("""
                INSERT INTO schema_cardinality_revision (perspective_id, revision, schema_revision, min_cardinality, max_cardinality,
                    min_on_create, max_going_forward)
                VALUES (:perspective, :revision, :schemaRevision, :min, :max, :minOnCreate, :maxGoingForward)
                """).param(PERSPECTIVE, perspectiveId).param(REVISION, revision.revision()).param(SCHEMA_REVISION, schemaRevision)
                .param("min", revision.min()).param("max", revision.max())
                .param("minOnCreate", revision.minOnCreate()).param("maxGoingForward", revision.maxGoingForward()).update();
    }

    /**
     * Updates the latest revision in place: for a change that needs no new revision.
     *
     * @param perspectiveId the perspective
     * @param schemaRevision the schema revision it's part of
     * @param revision the revision
     */
    public void update(UUID perspectiveId, long schemaRevision, Revision revision) {
        jdbcClient.sql("""
                UPDATE schema_cardinality_revision SET min_cardinality = :min, max_cardinality = :max, min_on_create = :minOnCreate,
                    max_going_forward = :maxGoingForward, schema_revision = :schemaRevision
                WHERE perspective_id = :perspective AND revision = :revision
                """).param(PERSPECTIVE, perspectiveId).param(REVISION, revision.revision()).param(SCHEMA_REVISION, schemaRevision)
                .param("min", revision.min()).param("max", revision.max())
                .param("minOnCreate", revision.minOnCreate()).param("maxGoingForward", revision.maxGoingForward()).update();
    }

    /**
     * Whether any of these item types has items: a new perspective's minimum can't apply to items made before it.
     *
     * @param itemTypeIds the item types
     * @return whether any has
     */
    public boolean anyItems(Collection<UUID> itemTypeIds) {
        if (itemTypeIds.isEmpty()) return false;
        return jdbcClient.sql("SELECT EXISTS (SELECT 1 FROM register_item WHERE item_type_id = ANY(:types))")
                .param("types", itemTypeIds.toArray(UUID[]::new)).query(Boolean.class).single();
    }
}

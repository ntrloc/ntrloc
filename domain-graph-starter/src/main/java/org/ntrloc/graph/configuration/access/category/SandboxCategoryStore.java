/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package org.ntrloc.graph.configuration.access.category;

import org.ntrloc.graph.configuration.access.lang.Pipeline;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.lang.Nullable;
import org.springframework.stereotype.Repository;
import tools.jackson.databind.ObjectMapper;

import java.time.Duration;
import java.time.OffsetDateTime;
import java.util.HashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

/**
 * A sandbox's own item categories, and the work of keeping them. Written only by SandboxCategories. Reads live's
 * register and ledger, never writes them.
 */
@Repository
public class SandboxCategoryStore {

    /**
     * One type a sandbox works out: starting (its copy of live's categories not made yet), or a pass with what's done and left.
     *
     * @param itemTypeId the item type
     * @param itemTypeName its name
     * @param starting whether its copy of live's categories isn't made yet
     * @param itemsDone how many are done
     * @param itemsLeft how many are left
     */
    public record TypeWork(UUID itemTypeId, String itemTypeName, boolean starting, long itemsDone, long itemsLeft) {}

    private static final String COL_ITEM_TYPE_ID = "item_type_id";
    private static final String PIPELINE = "pipeline";
    private static final String LIMIT = "limit";

    /**
     * A sandbox a worker holds, and where it has read live's ledger to.
     *
     * @param sandboxId the sandbox
     * @param ledgerPosition where it has read live's ledger to
     */
    public record Sync(UUID sandboxId, long ledgerPosition) {}

    /**
     * A type the sandbox holds, the pipeline it holds it under, and its pass.
     *
     * @param itemTypeId the item type
     * @param pipeline the pipeline it holds the type under
     * @param afterItemId the last item done; null from the first
     * @param passDone whether its pass is done
     */
    public record HeldType(UUID itemTypeId, Pipeline pipeline, @Nullable UUID afterItemId, boolean passDone) {}

    /**
     * A ledger entry past a sandbox's position. settled: old enough that no entry before it can still appear.
     *
     * @param sequenceNumber the entry's position
     * @param itemId the item
     * @param committed whether it has committed
     * @param settled whether no earlier entry can still appear
     * @param abandoned whether it is taken as never to commit
     */
    public record LedgerMark(long sequenceNumber, UUID itemId, boolean committed, boolean settled, boolean abandoned) {}

    /**
     * An item queued for working out again.
     *
     * @param itemId the item
     * @param itemTypeId the item type
     */
    public record Queued(UUID itemId, UUID itemTypeId) {}

    /**
     * A sandbox with work, as admins see it.
     *
     * @param sandboxId the sandbox
     * @param sandboxName its name
     * @param itemsQueued live edits it has yet to take in
     * @param startedAt when its work started
     * @param progressedAt when it last moved
     * @param failures how many items it couldn't do
     */
    public record Summary(UUID sandboxId, String sandboxName, long itemsQueued, OffsetDateTime startedAt, @Nullable OffsetDateTime progressedAt,
                          long failures) {}

    private static final String SANDBOX = "sandbox";
    private static final String TYPE = "type";

    private final JdbcClient jdbcClient;
    private final ObjectMapper objectMapper;

    /**
     * Creates the store.
     *
     * @param jdbcClient runs the SQL
     * @param objectMapper writes and reads pipelines
     */
    public SandboxCategoryStore(JdbcClient jdbcClient, ObjectMapper objectMapper) {
        this.jdbcClient = jdbcClient;
        this.objectMapper = objectMapper;
    }

    // --- Which sandboxes ---

    /** Every open sandbox with a changeset gets a sync row, reading live's ledger from its end now. */
    public void startNewSandboxes() {
        jdbcClient.sql("""
                INSERT INTO sandbox_category_sync (sandbox_id, ledger_position)
                SELECT s.id, COALESCE((SELECT MAX(sequence_number) FROM ledger_entry), 0)
                FROM sandbox s WHERE s.status = 'OPEN' AND s.changeset_id IS NOT NULL
                ON CONFLICT (sandbox_id) DO NOTHING
                """).update();
    }

    /**
     * How many sandboxes have work held.
     *
     * @return how many
     */
    public int syncCount() {
        return jdbcClient.sql("SELECT COUNT(*) FROM sandbox_category_sync").query(Integer.class).single();
    }

    /**
     * Locks the sandbox looked at longest ago that no other worker holds, and marks it looked at.
     *
     * @return the sandbox, or empty
     */
    public Optional<Sync> claimNext() {
        Optional<Sync> claimed = jdbcClient.sql("""
                SELECT sandbox_id, ledger_position FROM sandbox_category_sync
                ORDER BY checked_at NULLS FIRST, sandbox_id LIMIT 1 FOR UPDATE SKIP LOCKED
                """)
                .query((rs, _) -> new Sync(rs.getObject("sandbox_id", UUID.class), rs.getLong("ledger_position")))
                .optional();
        claimed.ifPresent(s -> jdbcClient.sql("UPDATE sandbox_category_sync SET checked_at = clock_timestamp() WHERE sandbox_id = :sandbox")
                .param(SANDBOX, s.sandboxId()).update());
        return claimed;
    }

    /**
     * Everything the sandbox holds goes: it's closed, or shows no changeset.
     *
     * @param sandboxId the sandbox
     */
    public void dropSandbox(UUID sandboxId) {
        for (String table : List.of("sandbox_item_category", "sandbox_category_queue", "sandbox_category_failure", "sandbox_category_type",
                "sandbox_category_sync")) {
            jdbcClient.sql("DELETE FROM " + table + " WHERE sandbox_id = :sandbox").param(SANDBOX, sandboxId).update();
        }
    }

    /**
     * Marks a sandbox looked at now.
     *
     * @param sandboxId the sandbox
     */
    public void touch(UUID sandboxId) {
        jdbcClient.sql("UPDATE sandbox_category_sync SET progressed_at = now() WHERE sandbox_id = :sandbox").param(SANDBOX, sandboxId).update();
    }

    // --- Held types ---

    /**
     * The types a sandbox holds.
     *
     * @param sandboxId the sandbox
     * @return the types
     */
    public List<HeldType> heldTypes(UUID sandboxId) {
        return jdbcClient.sql("""
                SELECT item_type_id, pipeline::text AS pipeline, after_item_id, pass_done FROM sandbox_category_type
                WHERE sandbox_id = :sandbox ORDER BY started_at, item_type_id
                """)
                .param(SANDBOX, sandboxId)
                .query((rs, _) -> new HeldType(rs.getObject(COL_ITEM_TYPE_ID, UUID.class), objectMapper.readValue(rs.getString(PIPELINE), Pipeline.class),
                        rs.getObject("after_item_id", UUID.class), rs.getBoolean("pass_done")))
                .list();
    }

    /**
     * The types a sandbox holds, by id.
     *
     * @param sandboxId the sandbox
     * @return the types' ids
     */
    public Set<UUID> heldTypeIds(UUID sandboxId) {
        return Set.copyOf(jdbcClient.sql("SELECT item_type_id FROM sandbox_category_type WHERE sandbox_id = :sandbox")
                .param(SANDBOX, sandboxId).query(UUID.class).list());
    }

    /**
     * Starts holding the type: its row, and a copy of live's categories for each of its items, together.
     *
     * @param sandboxId the sandbox
     * @param itemTypeId the item type
     * @param pipeline the pipeline it holds the type under
     */
    public void holdType(UUID sandboxId, UUID itemTypeId, Pipeline pipeline) {
        jdbcClient.sql("""
                INSERT INTO sandbox_category_type (sandbox_id, item_type_id, pipeline, items_total)
                VALUES (:sandbox, :type, CAST(:pipeline AS jsonb),
                        (SELECT COUNT(*) FROM register_item WHERE item_type_id = :type AND state = 'COMMITTED'))
                """).param(SANDBOX, sandboxId).param(TYPE, itemTypeId).param(PIPELINE, objectMapper.writeValueAsString(pipeline)).update();
        jdbcClient.sql("""
                INSERT INTO sandbox_item_category (sandbox_id, item_type_id, item_id, category_id)
                SELECT :sandbox, ri.item_type_id, ri.item_id, c.category_id
                FROM register_item ri JOIN register_item_category c ON c.register_item_id = ri.id
                WHERE ri.item_type_id = :type AND ri.state = 'COMMITTED'
                ON CONFLICT DO NOTHING
                """).param(SANDBOX, sandboxId).param(TYPE, itemTypeId).update();
    }

    /**
     * The type's pipeline changed: its pass starts again from the first item, and its failures are cleared.
     *
     * @param sandboxId the sandbox
     * @param itemTypeId the item type
     * @param pipeline the pipeline it holds the type under
     */
    public void restartType(UUID sandboxId, UUID itemTypeId, Pipeline pipeline) {
        jdbcClient.sql("DELETE FROM sandbox_category_failure WHERE sandbox_id = :sandbox AND item_type_id = :type")
                .param(SANDBOX, sandboxId).param(TYPE, itemTypeId).update();
        jdbcClient.sql("""
                UPDATE sandbox_category_type SET pipeline = CAST(:pipeline AS jsonb), after_item_id = NULL, pass_done = FALSE,
                    items_total = (SELECT COUNT(*) FROM register_item WHERE item_type_id = :type AND state = 'COMMITTED'),
                    items_done = 0, items_changed = 0, started_at = now(), progressed_at = NULL
                WHERE sandbox_id = :sandbox AND item_type_id = :type
                """).param(SANDBOX, sandboxId).param(TYPE, itemTypeId).param(PIPELINE, objectMapper.writeValueAsString(pipeline)).update();
    }

    /**
     * The type is no longer the changeset's own: it reads live's categories again.
     *
     * @param sandboxId the sandbox
     * @param itemTypeId the item type
     */
    public void dropType(UUID sandboxId, UUID itemTypeId) {
        for (String table : List.of("sandbox_item_category", "sandbox_category_queue", "sandbox_category_failure", "sandbox_category_type")) {
            jdbcClient.sql("DELETE FROM " + table + " WHERE sandbox_id = :sandbox AND item_type_id = :type")
                    .param(SANDBOX, sandboxId).param(TYPE, itemTypeId).update();
        }
    }

    // --- Live's ledger ---

    /**
     * Item entries past {@code position}, in order. An entry not yet committed may still commit. One that isn't settled may
     * have neighbours before it whose transactions haven't finished inserting. One left uncommitted past {@code abandonAfter}
     * is taken as never to commit.
     *
     * @param position the ledger position
     * @param limit at most this many
     * @param settle how long before an entry is settled
     * @param abandonAfter how long before an uncommitted entry is given up on
     * @return the entries
     */
    public List<LedgerMark> ledgerAfter(long position, int limit, Duration settle, Duration abandonAfter) {
        return jdbcClient.sql("""
                SELECT sequence_number, target_id, state = 'COMMITTED' AS committed,
                       created_date <= now() - make_interval(secs => :settle) AS settled,
                       created_date <= now() - make_interval(secs => :abandon) AS abandoned
                FROM ledger_entry WHERE sequence_number > :position AND target_type = 'ITEM'
                ORDER BY sequence_number LIMIT :limit
                """)
                .param("position", position).param(LIMIT, limit)
                .param("settle", settle.toMillis() / 1000.0).param("abandon", abandonAfter.toMillis() / 1000.0)
                .query((rs, _) -> new LedgerMark(rs.getLong("sequence_number"), rs.getObject("target_id", UUID.class), rs.getBoolean("committed"),
                        rs.getBoolean("settled"), rs.getBoolean("abandoned")))
                .list();
    }

    /**
     * Records how far a sandbox has read live's ledger.
     *
     * @param sandboxId the sandbox
     * @param position the ledger position
     */
    public void advanceLedger(UUID sandboxId, long position) {
        jdbcClient.sql("UPDATE sandbox_category_sync SET ledger_position = :position WHERE sandbox_id = :sandbox")
                .param(SANDBOX, sandboxId).param("position", position).update();
    }

    /**
     * Queues the items of types the sandbox holds (a deleted item by the type its rows have). How many were new.
     *
     * @param sandboxId the sandbox
     * @param itemIds the items
     * @return how many were new
     */
    public int enqueue(UUID sandboxId, Set<UUID> itemIds) {
        if (itemIds.isEmpty()) return 0;
        return jdbcClient.sql("""
                INSERT INTO sandbox_category_queue (sandbox_id, item_id, item_type_id)
                SELECT :sandbox, x.item_id, COALESCE(ri.item_type_id, held.item_type_id)
                FROM unnest(CAST(ARRAY[:items] AS uuid[])) AS x(item_id)
                LEFT JOIN register_item ri ON ri.item_id = x.item_id AND ri.state = 'COMMITTED'
                LEFT JOIN LATERAL (SELECT item_type_id FROM sandbox_item_category
                                   WHERE sandbox_id = :sandbox AND item_id = x.item_id LIMIT 1) held ON TRUE
                WHERE COALESCE(ri.item_type_id, held.item_type_id) IN (SELECT item_type_id FROM sandbox_category_type WHERE sandbox_id = :sandbox)
                ON CONFLICT (sandbox_id, item_id) DO NOTHING
                """).param(SANDBOX, sandboxId).param("items", itemIds).update();
    }

    /**
     * A sandbox's queued items.
     *
     * @param sandboxId the sandbox
     * @param limit at most this many
     * @return the items
     */
    public List<Queued> queued(UUID sandboxId, int limit) {
        return jdbcClient.sql("SELECT item_id, item_type_id FROM sandbox_category_queue WHERE sandbox_id = :sandbox ORDER BY queued_at, item_id LIMIT :limit")
                .param(SANDBOX, sandboxId).param(LIMIT, limit)
                .query((rs, _) -> new Queued(rs.getObject("item_id", UUID.class), rs.getObject(COL_ITEM_TYPE_ID, UUID.class)))
                .list();
    }

    /**
     * Takes an item off a sandbox's queue.
     *
     * @param sandboxId the sandbox
     * @param itemId the item
     */
    public void dequeue(UUID sandboxId, UUID itemId) {
        jdbcClient.sql("DELETE FROM sandbox_category_queue WHERE sandbox_id = :sandbox AND item_id = :item")
                .param(SANDBOX, sandboxId).param("item", itemId).update();
    }

    // --- Passes ---

    /**
     * Up to {@code limit} of the type's items after {@code afterItemId} (from the first when null), in item id order.
     *
     * @param itemTypeId the item type
     * @param afterItemId the last item done; null from the first
     * @param limit at most this many
     * @return the items' ids
     */
    public List<UUID> itemsAfter(UUID itemTypeId, @Nullable UUID afterItemId, int limit) {
        return jdbcClient.sql("""
                SELECT item_id FROM register_item
                WHERE item_type_id = :type AND state = 'COMMITTED' AND (CAST(:after AS UUID) IS NULL OR item_id > :after)
                ORDER BY item_id LIMIT :limit
                """).param(TYPE, itemTypeId).param("after", afterItemId).param(LIMIT, limit).query(UUID.class).list();
    }

    /**
     * Records a batch of a type's pass done.
     *
     * @param sandboxId the sandbox
     * @param itemTypeId the item type
     * @param afterItemId the last item done
     * @param done how many were done
     * @param changed how many changed
     * @param finished whether the pass is finished
     */
    public void advancePass(UUID sandboxId, UUID itemTypeId, UUID afterItemId, int done, int changed, boolean finished) {
        jdbcClient.sql("""
                UPDATE sandbox_category_type SET after_item_id = :after, items_done = items_done + :done,
                    items_changed = items_changed + :changed, progressed_at = now(), pass_done = :finished
                WHERE sandbox_id = :sandbox AND item_type_id = :type
                """).param(SANDBOX, sandboxId).param(TYPE, itemTypeId).param("after", afterItemId).param("done", done).param("changed", changed)
                .param("finished", finished).update();
    }

    /**
     * Ends a type's pass.
     *
     * @param sandboxId the sandbox
     * @param itemTypeId the item type
     */
    public void finishPass(UUID sandboxId, UUID itemTypeId) {
        jdbcClient.sql("UPDATE sandbox_category_type SET pass_done = TRUE, progressed_at = now() WHERE sandbox_id = :sandbox AND item_type_id = :type")
                .param(SANDBOX, sandboxId).param(TYPE, itemTypeId).update();
    }

    // --- An item's categories ---

    /**
     * Sets the item's categories in the sandbox; whether they changed.
     *
     * @param sandboxId the sandbox
     * @param itemTypeId the item type
     * @param itemId the item
     * @param categoryIds the categories
     * @return whether they changed
     */
    public boolean setCategories(UUID sandboxId, UUID itemTypeId, UUID itemId, Set<UUID> categoryIds) {
        Set<UUID> current = new HashSet<>(jdbcClient.sql("SELECT category_id FROM sandbox_item_category WHERE sandbox_id = :sandbox AND item_id = :item")
                .param(SANDBOX, sandboxId).param("item", itemId).query(UUID.class).list());
        if (current.equals(categoryIds)) return false;
        for (UUID gone : current) {
            if (!categoryIds.contains(gone)) {
                jdbcClient.sql("DELETE FROM sandbox_item_category WHERE sandbox_id = :sandbox AND item_id = :item AND category_id = :category")
                        .param(SANDBOX, sandboxId).param("item", itemId).param("category", gone).update();
            }
        }
        for (UUID added : categoryIds) {
            if (!current.contains(added)) {
                jdbcClient.sql("INSERT INTO sandbox_item_category (sandbox_id, item_type_id, item_id, category_id) VALUES (:sandbox, :type, :item, :category)")
                        .param(SANDBOX, sandboxId).param(TYPE, itemTypeId).param("item", itemId).param("category", added).update();
            }
        }
        return true;
    }

    /**
     * Forgets an item's categories in a sandbox.
     *
     * @param sandboxId the sandbox
     * @param itemId the item
     */
    public void removeItem(UUID sandboxId, UUID itemId) {
        jdbcClient.sql("DELETE FROM sandbox_item_category WHERE sandbox_id = :sandbox AND item_id = :item").param(SANDBOX, sandboxId).param("item", itemId).update();
    }

    /**
     * Records an item a sandbox couldn't work out.
     *
     * @param sandboxId the sandbox
     * @param itemTypeId the item type
     * @param itemId the item
     * @param reason why
     */
    public void recordFailure(UUID sandboxId, UUID itemTypeId, UUID itemId, String reason) {
        jdbcClient.sql("""
                INSERT INTO sandbox_category_failure (sandbox_id, item_type_id, item_id, reason) VALUES (:sandbox, :type, :item, :reason)
                ON CONFLICT (sandbox_id, item_id) DO UPDATE SET reason = EXCLUDED.reason, failed_at = now()
                """).param(SANDBOX, sandboxId).param(TYPE, itemTypeId).param("item", itemId).param("reason", reason).update();
    }

    // --- What admins see ---

    /**
     * Open sandboxes with a changeset, whether or not a worker has looked at them yet, and any still being dropped.
     *
     * @return the summaries
     */
    public List<Summary> summaries() {
        return jdbcClient.sql("""
                SELECT s.id AS sandbox_id, s.name, COALESCE(y.started_at, s.created_at) AS started_at, y.progressed_at,
                       (SELECT COUNT(*) FROM sandbox_category_queue q WHERE q.sandbox_id = s.id) AS queued,
                       (SELECT COUNT(*) FROM sandbox_category_failure f WHERE f.sandbox_id = s.id) AS failures
                FROM sandbox s LEFT JOIN sandbox_category_sync y ON y.sandbox_id = s.id
                WHERE (s.status = 'OPEN' AND s.changeset_id IS NOT NULL) OR y.sandbox_id IS NOT NULL
                ORDER BY started_at, s.name
                """)
                .query((rs, _) -> new Summary(rs.getObject("sandbox_id", UUID.class), rs.getString("name"), rs.getLong("queued"),
                        rs.getObject("started_at", OffsetDateTime.class), rs.getObject("progressed_at", OffsetDateTime.class), rs.getLong("failures")))
                .list();
    }

    /**
     * Each held type's pass (done and left counted now).
     *
     * @param sandboxId the sandbox
     * @return the passes
     */
    public List<TypeWork> passes(UUID sandboxId) {
        return jdbcClient.sql("""
                SELECT t.item_type_id, st.name, t.pass_done, t.items_done,
                       CASE WHEN t.pass_done THEN 0 ELSE (SELECT COUNT(*) FROM register_item ri WHERE ri.item_type_id = t.item_type_id
                            AND ri.state = 'COMMITTED' AND (t.after_item_id IS NULL OR ri.item_id > t.after_item_id)) END AS items_left
                FROM sandbox_category_type t JOIN schema_item st ON st.id = t.item_type_id
                WHERE t.sandbox_id = :sandbox ORDER BY st.name
                """)
                .param(SANDBOX, sandboxId)
                .query((rs, _) -> new TypeWork(rs.getObject(COL_ITEM_TYPE_ID, UUID.class), rs.getString("name"), false, rs.getLong("items_done"),
                        rs.getLong("items_left")))
                .list();
    }

    /**
     * How many of a type's items a sandbox has queued.
     *
     * @param sandboxId the sandbox
     * @param itemTypeId the item type
     * @return how many
     */
    public long queuedFor(UUID sandboxId, UUID itemTypeId) {
        return jdbcClient.sql("SELECT COUNT(*) FROM sandbox_category_queue WHERE sandbox_id = :sandbox AND item_type_id = :type")
                .param(SANDBOX, sandboxId).param(TYPE, itemTypeId).query(Long.class).single();
    }

    /**
     * How many of the type's items have other categories in the sandbox than in live.
     *
     * @param sandboxId the sandbox
     * @param itemTypeId the item type
     * @return how many
     */
    public long itemsDiffering(UUID sandboxId, UUID itemTypeId) {
        return jdbcClient.sql("""
                WITH live AS (SELECT ri.item_id, c.category_id FROM register_item ri JOIN register_item_category c ON c.register_item_id = ri.id
                              WHERE ri.item_type_id = :type AND ri.state = 'COMMITTED'),
                     mine AS (SELECT s.item_id, s.category_id FROM sandbox_item_category s
                              JOIN register_item ri ON ri.item_id = s.item_id AND ri.state = 'COMMITTED'
                              WHERE s.sandbox_id = :sandbox AND s.item_type_id = :type)
                SELECT COUNT(DISTINCT item_id) FROM ((SELECT * FROM live EXCEPT SELECT * FROM mine) UNION ALL (SELECT * FROM mine EXCEPT SELECT * FROM live)) d
                """).param(SANDBOX, sandboxId).param(TYPE, itemTypeId).query(Long.class).single();
    }

    /**
     * An item type's name.
     *
     * @param itemTypeId the item type
     * @return the name
     */
    public String itemTypeName(UUID itemTypeId) {
        return jdbcClient.sql("SELECT name FROM schema_item WHERE id = :type").param(TYPE, itemTypeId).query(String.class).optional().orElse("?");
    }
}

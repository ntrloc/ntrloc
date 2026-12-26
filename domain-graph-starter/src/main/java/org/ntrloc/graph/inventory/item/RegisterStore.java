/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package org.ntrloc.graph.inventory.item;

import org.ntrloc.graph.configuration.access.lang.FactResolver.LinkRef;

import org.ntrloc.graph.configuration.schema.SchemaChangeEvent;
import org.ntrloc.graph.configuration.schema.SchemaChangeListener;
import org.springframework.context.event.EventListener;
import org.springframework.jdbc.core.RowCallbackHandler;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.lang.Nullable;
import org.springframework.stereotype.Component;
import tools.jackson.databind.ObjectMapper;

import java.time.OffsetDateTime;
import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

/**
 * The register's storage: SQL against its own tables and nothing else. It knows the physical layout, never the schema;
 * writes arrive only from the coordinator. Also the FactResolver category pipelines read current values through, and
 * the keeper of each type's table as the schema changes.
 */
@Component
public class RegisterStore implements RegisterStoreReader, RegisterStoreWriter, SchemaChangeListener {

    private static final String PARAM_NEW_ID = "newId";

    private static final String STATE_CURRENT_STATE_ID = "currentStateId";

    private static final String PARAM_ITEM_ID = "itemId";
    private static final String PARAM_ITEM_TYPE_ID = "itemTypeId";
    private static final String COL_ITEM_ID = "item_id";
    private static final String COL_PROPERTIES = "properties";
    private static final String COL_STATES = "states";
    private static final String PARAM_TRANSACTION_ID = "transactionId";
    private static final String PARAM_LINK_ID = "linkId";
    private static final String PARAM_OLD_ID = "oldId";
    private static final String PARAM_REGISTER_ITEM_ID = "registerItemId";
    private static final String PARAM_CREATED_DATE = "createdDate";
    private static final String PARAM_CREATED_BY = "createdBy";
    private static final String PARAM_UPDATED_DATE = "updatedDate";
    private static final String PARAM_UPDATED_BY = "updatedBy";
    private static final String COL_CREATED_DATE = "created_date";
    private static final String COL_CREATED_BY = "created_by";
    private static final String PARAM_PERSPECTIVE_ID = "perspectiveId";
    private static final String COL_PERSPECTIVE_ID = "perspective_id";
    private static final String COL_CATEGORY_ID = "category_id";
    private static final String COL_LINK_ID = "link_id";
    private static final String COL_CONNECTED_ITEM_ID = "connected_item_id";
    private static final String PARAM_LIMIT = "limit";
    private static final String PARAM_PROPERTY_ID = "propertyId";

    private final JdbcClient jdbcClient;

    private final ObjectMapper objectMapper;

    /**
     * Creates the store.
     *
     * @param jdbcClient runs the SQL
     * @param objectMapper writes and reads property values
     */
    public RegisterStore(JdbcClient jdbcClient, ObjectMapper objectMapper) {
        this.jdbcClient = jdbcClient;
        this.objectMapper = objectMapper;
    }

    /**
     * An item type's register table.
     *
     * @param itemTypeId the item type
     * @return the table's name
     */
    public static String tableNameFor(UUID itemTypeId) {
        return "register_item_" + itemTypeId.toString().replace("-", "_");
    }

    /**
     * A link type's register table.
     *
     * @param linkTypeId the link type
     * @return the table's name
     */
    public static String linkTableNameFor(UUID linkTypeId) {
        return "register_item_item_link_" + linkTypeId.toString().replace("-", "_");
    }

    /** Every category id assigned to this item, for the batched per-page lookup used to resolve mode-2 (property/capability) checks. */
    @Override
    public Set<UUID> getCategoryIdsForItem(UUID itemId) {
        return Set.copyOf(jdbcClient.sql("""
                SELECT rim.category_id FROM register_item_category rim
                JOIN register_item ri ON ri.id = rim.register_item_id
                WHERE ri.item_id = :itemId AND ri.state = 'COMMITTED'
                """)
                .param(PARAM_ITEM_ID, itemId)
                .query((rs, _) -> rs.getObject(COL_CATEGORY_ID, UUID.class))
                .list());
    }

    @Override
    public Map<UUID, Map<UUID, Object>> committedValues(UUID itemTypeId, java.util.Collection<UUID> itemIds) {
        return currentPropertiesById(itemTypeId, itemIds);
    }

    @Override
    public Map<UUID, Map<UUID, Object>> committedLinkValues(UUID linkTypeId, java.util.Collection<UUID> linkIds) {
        Map<UUID, Map<UUID, Object>> values = new HashMap<>();
        if (linkIds.isEmpty()) return values;
        jdbcClient.sql("""
                SELECT rl.link_id, rt.properties::text AS properties FROM register_item_item_link rl JOIN %s rt ON rt.register_link_id = rl.id
                WHERE rl.link_id = ANY(:ids) AND rl.state = 'COMMITTED'
                """.formatted(linkTableNameFor(linkTypeId)))
                .param("ids", linkIds.toArray(UUID[]::new))
                .query((org.springframework.jdbc.core.RowCallbackHandler) rs -> values.put(rs.getObject(COL_LINK_ID, UUID.class),
                        new HashMap<>(toUuidKeyedMap(parseJson(objectMapper, rs.getString(COL_PROPERTIES), COL_PROPERTIES)))));
        return values;
    }

    @Override
    public Set<UUID> getCategoryIdsForItem(UUID itemId, CategorySource categories) {
        if (!(categories instanceof CategorySource.Sandbox sandbox) || findItemTypeId(itemId).filter(sandbox::holds).isEmpty()) {
            return getCategoryIdsForItem(itemId);
        }
        return Set.copyOf(jdbcClient.sql("SELECT category_id FROM sandbox_item_category WHERE sandbox_id = :sandboxId AND item_id = :itemId")
                .param("sandboxId", sandbox.sandboxId())
                .param(PARAM_ITEM_ID, itemId)
                .query(UUID.class)
                .list());
    }

    /** Category ids per item for a whole page at once -- one query, not one per item. */
    @Override
    public Map<UUID, Set<UUID>> getCategoryIdsForItems(Set<UUID> itemIds) {
        if (itemIds.isEmpty()) {
            return Map.of();
        }
        return jdbcClient.sql("""
                SELECT ri.item_id AS item_id, rim.category_id FROM register_item_category rim
                JOIN register_item ri ON ri.id = rim.register_item_id
                WHERE ri.item_id IN (:itemIds) AND ri.state = 'COMMITTED'
                """)
                .param("itemIds", itemIds)
                .query((rs, _) -> Map.entry(rs.getObject(COL_ITEM_ID, UUID.class), rs.getObject(COL_CATEGORY_ID, UUID.class)))
                .list().stream()
                .collect(Collectors.groupingBy(Map.Entry::getKey, Collectors.mapping(Map.Entry::getValue, Collectors.toSet())));
    }

    /** A jsonb column always holds valid JSON, but not necessarily an object; fail loudly if not. */
    @SuppressWarnings("unchecked")
    static Map<String, Object> parseJson(ObjectMapper objectMapper, String json, String column) {
        if (json == null) return Map.of();
        try {
            return objectMapper.readValue(json, Map.class);
        } catch (RuntimeException e) {
            throw new IllegalStateException("Failed to parse " + column + " JSONB", e);
        }
    }

    // --- Writes (the coordinator only) and the lookups the write side and category pipelines use ---

    // --- Write side: staged at prepare (UNCOMMITTED), flipped/cleaned up at commit/abort ---
    // Updates are never in-place: prepare stages a whole new row: commit deletes the old
    // committed row for the same business id and flips the new one to COMMITTED.

    @Override
    public UUID stageItemCreate(UUID itemId, UUID itemTypeId, Map<UUID, Object> properties, Map<UUID, UUID> initialStates,
                                 StagingContext staging) {
        Map<String, Object> states = new HashMap<>();
        initialStates.forEach((stateMachineId, stateId) -> states.put(stateMachineId.toString(), Map.of(STATE_CURRENT_STATE_ID, stateId.toString())));

        return insertItemRow(itemId, itemTypeId, keysToStrings(properties), states, staging.transactionId(), RecordAudit.created(staging));
    }

    /**
     * Stages an existing item's new row, once per item per transaction: the caller merges every entry for an item
     * first, since two stagings would each copy the same committed row. Any of the three changes may be empty. Ended
     * machines leave the item's states entirely. Transitions aren't checked here; ItemWriteService does that.
     */
    @Override
    public UUID stageItemChange(UUID itemId, Map<UUID, Object> propertiesDiff, Map<UUID, UUID> stateChanges,
                                 Set<UUID> stateMachinesEnded, StagingContext staging) {
        UUID itemTypeId = findItemTypeId(itemId).orElseThrow();

        var current = jdbcClient.sql("""
                SELECT ri.id AS current_register_item_id, rt.properties::text AS properties, rt.states::text AS states,
                       ri.created_date AS created_date, ri.created_by AS created_by
                FROM register_item ri
                JOIN %s rt ON rt.register_item_id = ri.id
                WHERE ri.item_id = :itemId AND ri.state = 'COMMITTED'
                """.formatted(tableNameFor(itemTypeId)))
                .param(PARAM_ITEM_ID, itemId)
                .query((rs, _) -> new CurrentItemRecord(
                        rs.getObject("current_register_item_id", UUID.class),
                        parseJson(objectMapper, rs.getString(COL_PROPERTIES), COL_PROPERTIES), parseJson(objectMapper, rs.getString(COL_STATES), COL_STATES),
                        rs.getObject(COL_CREATED_DATE, OffsetDateTime.class), rs.getObject(COL_CREATED_BY, UUID.class)))
                .single();

        Map<String, Object> mergedProperties = propertiesDiff.isEmpty()
                ? current.properties()
                : mergeProperties(current.properties(), keysToStrings(propertiesDiff));

        Map<String, Object> mergedStates = new HashMap<>(current.states());
        stateChanges.forEach((stateMachineId, stateId) -> mergedStates.put(stateMachineId.toString(), Map.of(STATE_CURRENT_STATE_ID, stateId.toString())));
        stateMachinesEnded.forEach(stateMachineId -> mergedStates.remove(stateMachineId.toString()));

        return insertItemRow(itemId, itemTypeId, mergedProperties, mergedStates, staging.transactionId(),
                RecordAudit.updated(current.createdDate(), current.createdBy(), staging));
    }

    private record CurrentItemRecord(UUID registerItemId, Map<String, Object> properties, Map<String, Object> states,
                                          OffsetDateTime createdDate, UUID createdBy) {}

    /**
     * The audit columns describe the item, not this row version (see RecordAudit). The nullable pair needs explicit
     * ::timestamptz/::uuid casts, or the driver can't type a bound null.
     */
    private UUID insertItemRow(UUID itemId, UUID itemTypeId, Map<String, Object> properties, Map<String, Object> states,
                                UUID transactionId, RecordAudit audit) {
        UUID registerItemId = jdbcClient.sql("""
                INSERT INTO register_item (item_id, item_type_id, state, transaction_id, created_date, created_by, updated_date, updated_by)
                VALUES (:itemId, :itemTypeId, 'UNCOMMITTED', :transactionId, :createdDate, :createdBy, :updatedDate::timestamptz, :updatedBy::uuid)
                RETURNING id
                """)
                .param(PARAM_ITEM_ID, itemId)
                .param(PARAM_ITEM_TYPE_ID, itemTypeId)
                .param(PARAM_TRANSACTION_ID, transactionId)
                .param(PARAM_CREATED_DATE, audit.createdDate())
                .param(PARAM_CREATED_BY, audit.createdBy())
                .param(PARAM_UPDATED_DATE, audit.updatedDate())
                .param(PARAM_UPDATED_BY, audit.updatedBy())
                .query(UUID.class)
                .single();

        jdbcClient.sql("INSERT INTO %s (register_item_id, properties, states) VALUES (:registerItemId, :properties::jsonb, :states::jsonb)"
                .formatted(tableNameFor(itemTypeId)))
                .param(PARAM_REGISTER_ITEM_ID, registerItemId)
                .param(COL_PROPERTIES, writeProperties(properties))
                .param(COL_STATES, writeProperties(states))
                .update();

        return registerItemId;
    }

    @Override
    public List<UUID> itemIdsOfType(UUID itemTypeId, int limit) {
        return jdbcClient.sql("""
                SELECT item_id FROM register_item WHERE item_type_id = :itemTypeId AND state = 'COMMITTED' ORDER BY item_id LIMIT :limit
                """)
                .param(PARAM_ITEM_TYPE_ID, itemTypeId).param(PARAM_LIMIT, limit).query(UUID.class).list();
    }

    @Override
    public long countItemsHolding(UUID itemTypeId, UUID propertyId) {
        return jdbcClient.sql("""
                        SELECT count(*) FROM register_item ri JOIN %s rt ON rt.register_item_id = ri.id
                        WHERE ri.item_type_id = :itemTypeId AND ri.state = 'COMMITTED' AND jsonb_exists(rt.properties, CAST(:propertyId AS text))
                        """.formatted(tableNameFor(itemTypeId)))
                .param(PARAM_ITEM_TYPE_ID, itemTypeId).param(PARAM_PROPERTY_ID, propertyId.toString())
                .query(Long.class).single();
    }

    @Override
    public long countLinksHolding(UUID linkTypeId, UUID propertyId) {
        return jdbcClient.sql("""
                SELECT count(*) FROM register_item_item_link rl JOIN %s rt ON rt.register_link_id = rl.id
                WHERE rl.state = 'COMMITTED' AND jsonb_exists(rt.properties, CAST(:propertyId AS text))
                """.formatted(linkTableNameFor(linkTypeId))).param(PARAM_PROPERTY_ID, propertyId.toString()).query(Long.class).single();
    }

    @Override
    public long countLinksOfType(UUID linkTypeId) {
        return jdbcClient.sql("SELECT count(*) FROM register_item_item_link WHERE link_definition_id = :linkTypeId AND state = 'COMMITTED'")
                .param("linkTypeId", linkTypeId).query(Long.class).single();
    }

    @Override
    public long countItemsByLinkCount(UUID itemTypeId, UUID perspectiveId, boolean above, int limit) {
        return jdbcClient.sql("""
                SELECT count(*) FROM register_item ri
                WHERE ri.item_type_id = :itemTypeId AND ri.state = 'COMMITTED' AND (
                    SELECT count(*) FROM register_item_item_link_perspective rilp JOIN register_item_item_link rl ON rl.id = rilp.register_link_id
                    WHERE rilp.register_item_id = ri.id AND rl.state = 'COMMITTED' AND rilp.perspective_id = :perspectiveId
                ) %s :limit
                """.formatted(above ? ">" : "<"))
                .param(PARAM_ITEM_TYPE_ID, itemTypeId).param(PARAM_PERSPECTIVE_ID, perspectiveId).param(PARAM_LIMIT, limit)
                .query(Long.class).single();
    }

    @Override
    public long countItemsOfType(UUID itemTypeId) {
        return jdbcClient.sql("SELECT count(*) FROM register_item WHERE item_type_id = :itemTypeId AND state = 'COMMITTED'")
                .param(PARAM_ITEM_TYPE_ID, itemTypeId).query(Long.class).single();
    }

    @Override
    public Optional<UUID> findItemTypeId(UUID itemId) {
        return jdbcClient.sql("SELECT item_type_id FROM register_item WHERE item_id = :itemId AND state = 'COMMITTED'")
                .param(PARAM_ITEM_ID, itemId)
                .query(UUID.class)
                .optional();
    }

    @Override
    public Map<UUID, UUID> itemTypeIds(java.util.Collection<UUID> itemIds) {
        Map<UUID, UUID> types = new HashMap<>();
        if (itemIds.isEmpty()) return types;
        jdbcClient.sql("SELECT item_id, item_type_id FROM register_item WHERE item_id = ANY(:ids) AND state = 'COMMITTED'")
                .param("ids", itemIds.toArray(UUID[]::new))
                .query((org.springframework.jdbc.core.RowCallbackHandler) rs ->
                        types.put(rs.getObject(COL_ITEM_ID, UUID.class), rs.getObject("item_type_id", UUID.class)));
        return types;
    }

    /**
     * The item's committed properties with an update's diff applied, by property id: what a category pipeline evaluates
     * the item as.
     */
    @Override
    public Map<UUID, Object> resolveMergedPropertiesById(UUID itemId, UUID itemTypeId, Map<UUID, Object> propertiesDiff) {
        Map<String, Object> currentById = currentPropertiesByIdString(itemId, itemTypeId);
        Map<String, Object> mergedById = propertiesDiff.isEmpty()
                ? currentById
                : mergeProperties(currentById, keysToStrings(propertiesDiff));
        return toUuidKeyedMap(mergedById);
    }

    /** This item's current committed properties, keyed by property id -- what NoOpMutationFilter compares an incoming diff against. */
    @Override
    public Map<UUID, Map<UUID, Object>> currentPropertiesById(UUID itemTypeId, java.util.Collection<UUID> itemIds) {
        Map<UUID, Map<UUID, Object>> values = new HashMap<>();
        if (itemIds.isEmpty()) return values;
        jdbcClient.sql("""
                SELECT ri.item_id, rt.properties::text AS properties FROM register_item ri JOIN %s rt ON rt.register_item_id = ri.id
                WHERE ri.item_id = ANY(:ids) AND ri.state = 'COMMITTED'
                """.formatted(tableNameFor(itemTypeId)))
                .param("ids", itemIds.toArray(UUID[]::new))
                .query((org.springframework.jdbc.core.RowCallbackHandler) rs -> values.put(rs.getObject(COL_ITEM_ID, UUID.class),
                        new HashMap<>(toUuidKeyedMap(parseJson(objectMapper, rs.getString(COL_PROPERTIES), COL_PROPERTIES)))));
        return values;
    }

    @Override
    public Map<UUID, Object> currentPropertiesById(UUID itemId, UUID itemTypeId) {
        return toUuidKeyedMap(currentPropertiesByIdString(itemId, itemTypeId));
    }

    private Map<String, Object> currentPropertiesByIdString(UUID itemId, UUID itemTypeId) {
        String currentJson = jdbcClient.sql("""
                SELECT rt.properties::text AS properties
                FROM register_item ri
                JOIN %s rt ON rt.register_item_id = ri.id
                WHERE ri.item_id = :itemId AND ri.state = 'COMMITTED'
                """.formatted(tableNameFor(itemTypeId)))
                .param(PARAM_ITEM_ID, itemId)
                .query(String.class)
                .single();
        return parseJson(objectMapper, currentJson, COL_PROPERTIES);
    }

    /** This link's current committed properties, keyed by property id -- the link counterpart to currentPropertiesById. */
    @Override
    public Map<UUID, Object> currentLinkPropertiesById(UUID linkId, UUID linkTypeId) {
        return toUuidKeyedMap(currentLinkPropertiesByIdString(linkId, linkTypeId));
    }

    private Map<String, Object> currentLinkPropertiesByIdString(UUID linkId, UUID linkTypeId) {
        String currentJson = jdbcClient.sql("""
                SELECT rt.properties::text AS properties
                FROM register_item_item_link rl
                JOIN %s rt ON rt.register_link_id = rl.id
                WHERE rl.link_id = :linkId AND rl.state = 'COMMITTED'
                """.formatted(linkTableNameFor(linkTypeId)))
                .param(PARAM_LINK_ID, linkId)
                .query(String.class)
                .single();
        return parseJson(objectMapper, currentJson, COL_PROPERTIES);
    }

    // Link counterpart to resolveMergedPropertiesById -- merges an update's property diff onto the
    // link's current committed properties, keyed by property id.
    @Override
    public Map<UUID, Object> resolveMergedLinkPropertiesById(UUID linkId, UUID linkTypeId, Map<UUID, Object> propertiesDiff) {
        Map<String, Object> currentById = currentLinkPropertiesByIdString(linkId, linkTypeId);
        Map<String, Object> mergedById = propertiesDiff.isEmpty()
                ? currentById
                : mergeProperties(currentById, keysToStrings(propertiesDiff));
        return toUuidKeyedMap(mergedById);
    }

    // Does a COMMITTED link already exist between these exact two endpoints (same perspectives,
    // same items)? Matching on both perspective ids already pins down the link type -- a
    // perspective id belongs to exactly one schema_item_item_link definition -- so no separate link-type
    // filter is needed.
    @Override
    public Optional<UUID> findExistingLinkId(RegisterLinkEndpoint endpointA, RegisterLinkEndpoint endpointB) {
        return jdbcClient.sql("""
                SELECT rl.link_id
                FROM register_item_item_link rl
                JOIN register_item_item_link_perspective rilp_a ON rilp_a.register_link_id = rl.id
                JOIN register_item ri_a ON ri_a.id = rilp_a.register_item_id
                JOIN register_item_item_link_perspective rilp_b ON rilp_b.register_link_id = rl.id
                JOIN register_item ri_b ON ri_b.id = rilp_b.register_item_id
                WHERE rl.state = 'COMMITTED'
                  AND rilp_a.perspective_id = :perspectiveA AND ri_a.item_id = :itemA
                  AND rilp_b.perspective_id = :perspectiveB AND ri_b.item_id = :itemB
                """)
                .param("perspectiveA", endpointA.perspectiveId())
                .param("itemA", endpointA.itemId())
                .param("perspectiveB", endpointB.perspectiveId())
                .param("itemB", endpointB.itemId())
                .query(UUID.class)
                .optional();
    }

    /** Does a COMMITTED link currently exist under this id? */
    @Override
    public boolean linkExists(UUID linkId) {
        return jdbcClient.sql("SELECT 1 FROM register_item_item_link WHERE link_id = :linkId AND state = 'COMMITTED'")
                .param(PARAM_LINK_ID, linkId)
                .query(Integer.class)
                .optional()
                .isPresent();
    }

    private Map<UUID, Object> toUuidKeyedMap(Map<String, Object> byIdString) {
        Map<UUID, Object> result = new HashMap<>();
        byIdString.forEach((id, value) -> result.put(UUID.fromString(id), value));
        return result;
    }

    @Override
    public void commitItem(UUID itemId, UUID transactionId, UUID commitId) {
        UUID stagedRegisterItemId = jdbcClient.sql("""
                SELECT id FROM register_item WHERE item_id = :itemId AND transaction_id = :transactionId AND state = 'UNCOMMITTED'
                """)
                .param(PARAM_ITEM_ID, itemId)
                .param(PARAM_TRANSACTION_ID, transactionId)
                .query(UUID.class)
                .single();

        Optional<UUID> oldRegisterItemId = jdbcClient.sql("""
                SELECT id FROM register_item WHERE item_id = :itemId AND state = 'COMMITTED' AND id != :stagedRegisterItemId
                """)
                .param(PARAM_ITEM_ID, itemId)
                .param("stagedRegisterItemId", stagedRegisterItemId)
                .query(UUID.class)
                .optional();

        // An update replaces the row wholesale (new surrogate id), but existing perspective rows
        // still point at the old one -- move them forward before deleting it, or the FK from
        // register_item_item_link_perspective (no cascade on that side) blocks the delete.
        if (oldRegisterItemId.isPresent()) {
            jdbcClient.sql("UPDATE register_item_item_link_perspective SET register_item_id = :newId WHERE register_item_id = :oldId")
                    .param(PARAM_NEW_ID, stagedRegisterItemId)
                    .param(PARAM_OLD_ID, oldRegisterItemId.get())
                    .update();

            // So do the item's binary links, committed and staged.
            jdbcClient.sql("UPDATE register_item_binary_link SET register_item_id = :newId WHERE register_item_id = :oldId")
                    .param(PARAM_NEW_ID, stagedRegisterItemId)
                    .param(PARAM_OLD_ID, oldRegisterItemId.get())
                    .update();

            // register_item_category also FKs to register_item.id, ON DELETE CASCADE -- without this,
            // the DELETE below would silently wipe every category this item had. Same "row-swap
            // forgot to carry something forward" bug class as the states carry-forward fix, just via
            // an FK cascade instead of a missing field.
            jdbcClient.sql("UPDATE register_item_category SET register_item_id = :newId WHERE register_item_id = :oldId")
                    .param(PARAM_NEW_ID, stagedRegisterItemId)
                    .param(PARAM_OLD_ID, oldRegisterItemId.get())
                    .update();

            jdbcClient.sql("DELETE FROM register_item WHERE id = :oldId")
                    .param(PARAM_OLD_ID, oldRegisterItemId.get())
                    .update();
        }

        // No updated_date/updated_by stamp here -- staging (insertItemRow) already wrote the
        // correct final values, taken from the exact same prepare() call's actor/timestamp. A
        // fresh NOW() here would silently drift from the ledger entry that actually caused this.
        jdbcClient.sql("UPDATE register_item SET state = 'COMMITTED', commit_id = :commitId WHERE id = :stagedRegisterItemId")
                .param("commitId", commitId)
                .param("stagedRegisterItemId", stagedRegisterItemId)
                .update();
    }

    @Override
    public void deleteItem(UUID itemId) {
        jdbcClient.sql("DELETE FROM register_item WHERE item_id = :itemId AND state = 'COMMITTED'")
                .param(PARAM_ITEM_ID, itemId)
                .update();
    }

    @Override
    public UUID stageLinkCreate(UUID linkId, UUID linkTypeId, RegisterLinkEndpoint endpointA, RegisterLinkEndpoint endpointB,
                                 Map<UUID, Object> properties, StagingContext staging) {
        UUID registerLinkId = insertLinkRow(linkId, linkTypeId, keysToStrings(properties), staging.transactionId(), RecordAudit.created(staging));
        insertPerspectiveRows(registerLinkId, List.of(endpointA, endpointB), staging.transactionId());
        return registerLinkId;
    }

    @Override
    public Optional<UUID> findLinkTypeId(UUID linkId) {
        return jdbcClient.sql("SELECT link_definition_id FROM register_item_item_link WHERE link_id = :linkId AND state = 'COMMITTED'")
                .param(PARAM_LINK_ID, linkId)
                .query(UUID.class)
                .optional();
    }

    // How many committed links currently use this perspective for this item -- what
    // MutationRequestProcessor.checkLinkPerspectiveCardinality baselines a new delta against for an
    // item that already existed before this request (a brand new item's own baseline is zero,
    // never queried at all).
    @Override
    public int countLinksForPerspective(UUID itemId, UUID perspectiveId) {
        return jdbcClient.sql("""
                SELECT count(*) FROM register_item_item_link_perspective rilp
                JOIN register_item_item_link rl ON rl.id = rilp.register_link_id
                JOIN register_item ri ON ri.id = rilp.register_item_id
                WHERE ri.item_id = :itemId AND ri.state = 'COMMITTED'
                  AND rl.state = 'COMMITTED' AND rilp.perspective_id = :perspectiveId
                """)
                .param(PARAM_ITEM_ID, itemId)
                .param(PARAM_PERSPECTIVE_ID, perspectiveId)
                .query(Integer.class)
                .single();
    }

    @Override
    public Map<UUID, Integer> countLinksForPerspective(Collection<UUID> itemIds, UUID perspectiveId) {
        Map<UUID, Integer> counts = new HashMap<>();
        if (itemIds.isEmpty()) return counts;
        jdbcClient.sql("""
                SELECT ri.item_id, count(*) AS links FROM register_item_item_link_perspective rilp
                JOIN register_item_item_link rl ON rl.id = rilp.register_link_id
                JOIN register_item ri ON ri.id = rilp.register_item_id
                WHERE ri.item_id = ANY(:itemIds) AND ri.state = 'COMMITTED'
                  AND rl.state = 'COMMITTED' AND rilp.perspective_id = :perspectiveId
                GROUP BY ri.item_id
                """)
                .param("itemIds", itemIds.toArray(UUID[]::new))
                .param(PARAM_PERSPECTIVE_ID, perspectiveId)
                .query((org.springframework.jdbc.core.RowCallbackHandler) rs -> counts.put(rs.getObject(COL_ITEM_ID, UUID.class), rs.getInt("links")));
        return counts;
    }

    // A link's two current endpoints, by (perspectiveId, itemId) -- what a ItemLinkDeleteMutation needs
    // to know which perspective-cardinality counts it's about to lower, since the mutation itself
    // only ever carries the linkId. Mirrors the endpoint-lookup query stageLinkUpdate's own re-point
    // step already runs, just against the link's own id instead of its about-to-be-replaced register row.
    @Override
    public List<RegisterLinkEndpoint> findLinkEndpoints(UUID linkId) {
        return jdbcClient.sql("""
                SELECT rilp.perspective_id, ri.item_id
                FROM register_item_item_link_perspective rilp
                JOIN register_item_item_link rl ON rl.id = rilp.register_link_id
                JOIN register_item ri ON ri.id = rilp.register_item_id
                WHERE rl.link_id = :linkId AND rl.state = 'COMMITTED' AND ri.state = 'COMMITTED'
                """)
                .param(PARAM_LINK_ID, linkId)
                .query((rs, _) -> new RegisterLinkEndpoint(
                        rs.getObject(COL_PERSPECTIVE_ID, UUID.class),
                        rs.getObject(COL_ITEM_ID, UUID.class)))
                .list();
    }

    @Override
    public UUID stageLinkUpdate(UUID linkId, Map<UUID, Object> propertiesDiff, StagingContext staging) {
        var current = jdbcClient.sql("""
                SELECT id AS current_register_link_id, created_date, created_by
                FROM register_item_item_link WHERE link_id = :linkId AND state = 'COMMITTED'
                """)
                .param(PARAM_LINK_ID, linkId)
                .query((rs, _) -> new CurrentLinkRecord(
                        rs.getObject("current_register_link_id", UUID.class),
                        rs.getObject(COL_CREATED_DATE, OffsetDateTime.class), rs.getObject(COL_CREATED_BY, UUID.class)))
                .single();
        UUID currentRegisterLinkId = current.registerLinkId();

        UUID linkTypeId = findLinkTypeId(linkId).orElseThrow();

        Map<String, Object> currentProperties = jdbcClient.sql("SELECT properties::text AS properties FROM %s WHERE register_link_id = :id"
                .formatted(linkTableNameFor(linkTypeId)))
                .param("id", currentRegisterLinkId)
                .query((rs, _) -> parseJson(objectMapper, rs.getString(COL_PROPERTIES), COL_PROPERTIES))
                .single();

        Map<String, Object> merged = mergeProperties(currentProperties, keysToStrings(propertiesDiff));
        UUID registerLinkId = insertLinkRow(linkId, linkTypeId, merged, staging.transactionId(),
                RecordAudit.updated(current.createdDate(), current.createdBy(), staging));

        // Endpoints don't change on an update: re-resolve each one to whichever register_item row currently
        // represents it in this transaction, since an endpoint's own item may itself be concurrently staged for update
        // in the same transaction.
        List<RegisterLinkEndpoint> endpoints = jdbcClient.sql("""
                SELECT rilp.perspective_id, ri.item_id
                FROM register_item_item_link_perspective rilp
                JOIN register_item ri ON ri.id = rilp.register_item_id
                WHERE rilp.register_link_id = :oldLinkId
                """)
                .param("oldLinkId", currentRegisterLinkId)
                .query((rs, _) -> new RegisterLinkEndpoint(
                        rs.getObject(COL_PERSPECTIVE_ID, UUID.class),
                        rs.getObject(COL_ITEM_ID, UUID.class)))
                .list();
        insertPerspectiveRows(registerLinkId, endpoints, staging.transactionId());

        return registerLinkId;
    }

    private record CurrentLinkRecord(UUID registerLinkId, OffsetDateTime createdDate, UUID createdBy) {}

    /**
     * A row's audit columns. created* describe the item or link itself, so an update carries them forward from the row
     * it supersedes. updated* stay null until the first real update: the creator hasn't also "updated" what they just
     * created.
     */
    private record RecordAudit(OffsetDateTime createdDate, UUID createdBy, @Nullable OffsetDateTime updatedDate, @Nullable UUID updatedBy) {

        static RecordAudit created(StagingContext staging) {
            return new RecordAudit(staging.createdDate(), staging.actorUserId(), null, null);
        }

        static RecordAudit updated(OffsetDateTime createdDate, UUID createdBy, StagingContext staging) {
            return new RecordAudit(createdDate, createdBy, staging.createdDate(), staging.actorUserId());
        }
    }

    /** Same audit semantics and casts as insertItemRow. */
    private UUID insertLinkRow(UUID linkId, UUID linkTypeId, Map<String, Object> properties, UUID transactionId, RecordAudit audit) {
        UUID registerLinkId = jdbcClient.sql("""
                INSERT INTO register_item_item_link (link_id, link_definition_id, state, transaction_id, created_date, created_by, updated_date, updated_by)
                VALUES (:linkId, :linkTypeId, 'UNCOMMITTED', :transactionId, :createdDate, :createdBy, :updatedDate::timestamptz, :updatedBy::uuid)
                RETURNING id
                """)
                .param(PARAM_LINK_ID, linkId)
                .param("linkTypeId", linkTypeId)
                .param(PARAM_TRANSACTION_ID, transactionId)
                .param(PARAM_CREATED_DATE, audit.createdDate())
                .param(PARAM_CREATED_BY, audit.createdBy())
                .param(PARAM_UPDATED_DATE, audit.updatedDate())
                .param(PARAM_UPDATED_BY, audit.updatedBy())
                .query(UUID.class)
                .single();

        jdbcClient.sql("INSERT INTO %s (register_link_id, properties) VALUES (:registerLinkId, :properties::jsonb)"
                .formatted(linkTableNameFor(linkTypeId)))
                .param("registerLinkId", registerLinkId)
                .param(COL_PROPERTIES, writeProperties(properties))
                .update();

        return registerLinkId;
    }

    private void insertPerspectiveRows(UUID registerLinkId, List<RegisterLinkEndpoint> endpoints, UUID transactionId) {
        for (RegisterLinkEndpoint endpoint : endpoints) {
            UUID registerItemId = resolveRegisterItemId(endpoint.itemId(), transactionId);
            jdbcClient.sql("""
                    INSERT INTO register_item_item_link_perspective (register_link_id, perspective_id, register_item_id)
                    VALUES (:registerLinkId, :perspectiveId, :registerItemId)
                    """)
                    .param("registerLinkId", registerLinkId)
                    .param(PARAM_PERSPECTIVE_ID, endpoint.perspectiveId())
                    .param(PARAM_REGISTER_ITEM_ID, registerItemId)
                    .update();
        }
    }

    @Override
    public void commitLink(UUID linkId, UUID transactionId, UUID commitId) {
        UUID stagedRegisterLinkId = jdbcClient.sql("""
                SELECT id FROM register_item_item_link WHERE link_id = :linkId AND transaction_id = :transactionId AND state = 'UNCOMMITTED'
                """)
                .param(PARAM_LINK_ID, linkId)
                .param(PARAM_TRANSACTION_ID, transactionId)
                .query(UUID.class)
                .single();

        jdbcClient.sql("DELETE FROM register_item_item_link WHERE link_id = :linkId AND state = 'COMMITTED' AND id != :stagedRegisterLinkId")
                .param(PARAM_LINK_ID, linkId)
                .param("stagedRegisterLinkId", stagedRegisterLinkId)
                .update();

        // No updated_date/updated_by stamp here -- same reasoning as commitItem's own comment.
        jdbcClient.sql("UPDATE register_item_item_link SET state = 'COMMITTED', commit_id = :commitId WHERE id = :stagedRegisterLinkId")
                .param("commitId", commitId)
                .param("stagedRegisterLinkId", stagedRegisterLinkId)
                .update();
    }

    @Override
    public void deleteLink(UUID linkId) {
        jdbcClient.sql("DELETE FROM register_item_item_link WHERE link_id = :linkId AND state = 'COMMITTED'")
                .param(PARAM_LINK_ID, linkId)
                .update();
    }

    // Categories are never staged (see LedgerRegisterCoordinatorImpl.prepare) -- unlike a create/
    // update, there's no new register_item/register_item_item_link row being built, just a plain
    // insert/delete against an already-COMMITTED one, applied directly at commit like a delete.
    @Override
    public void postItemCategoryAdd(UUID itemId, UUID categoryId) {
        jdbcClient.sql("""
                INSERT INTO register_item_category (register_item_id, category_id)
                SELECT id, :categoryId FROM register_item WHERE item_id = :itemId AND state = 'COMMITTED'
                ON CONFLICT DO NOTHING
                """)
                .param(PARAM_ITEM_ID, itemId)
                .param("categoryId", categoryId)
                .update();
    }

    @Override
    public void postItemCategoryRemove(UUID itemId, UUID categoryId) {
        jdbcClient.sql("""
                DELETE FROM register_item_category
                WHERE category_id = :categoryId
                  AND register_item_id = (SELECT id FROM register_item WHERE item_id = :itemId AND state = 'COMMITTED')
                """)
                .param(PARAM_ITEM_ID, itemId)
                .param("categoryId", categoryId)
                .update();
    }

    // FactResolver's own item-traversal method -- see that interface's class comment for why
    // this class implements it directly rather than through a separate adapter: every data access it
    // needs already lives here. Same join shape as findLinksForItem just below, narrowed to one
    // named perspective (as seen from itemId's own side) instead of every link the item has.
    @Override
    public List<UUID> linkedItemIds(UUID itemId, UUID linkPerspectiveId) {
        return jdbcClient.sql("""
                SELECT ri_other.item_id AS connected_item_id
                FROM register_item ri_mine
                JOIN register_item_item_link_perspective rilp_mine  ON rilp_mine.register_item_id = ri_mine.id
                JOIN register_item_item_link                 rl          ON rl.id = rilp_mine.register_link_id AND rl.state = 'COMMITTED'
                JOIN register_item_item_link_perspective rilp_other ON rilp_other.register_link_id = rl.id AND rilp_other.id != rilp_mine.id
                JOIN register_item                 ri_other    ON ri_other.id = rilp_other.register_item_id
                WHERE ri_mine.item_id = :itemId AND ri_mine.state = 'COMMITTED'
                  AND rilp_mine.perspective_id = :perspectiveId
                """)
                .param(PARAM_ITEM_ID, itemId)
                .param(PARAM_PERSPECTIVE_ID, linkPerspectiveId)
                .query(UUID.class)
                .list();
    }

    @Override
    public Map<UUID, List<UUID>> linkedItemIds(java.util.Collection<UUID> itemIds, UUID linkPerspectiveId) {
        Map<UUID, List<UUID>> linked = new HashMap<>();
        if (itemIds.isEmpty()) return linked;
        jdbcClient.sql("""
                SELECT ri_mine.item_id AS item_id, ri_other.item_id AS connected_item_id
                FROM register_item ri_mine
                JOIN register_item_item_link_perspective rilp_mine  ON rilp_mine.register_item_id = ri_mine.id
                JOIN register_item_item_link                 rl          ON rl.id = rilp_mine.register_link_id AND rl.state = 'COMMITTED'
                JOIN register_item_item_link_perspective rilp_other ON rilp_other.register_link_id = rl.id AND rilp_other.id != rilp_mine.id
                JOIN register_item                 ri_other    ON ri_other.id = rilp_other.register_item_id
                WHERE ri_mine.item_id = ANY(:ids) AND ri_mine.state = 'COMMITTED'
                  AND rilp_mine.perspective_id = :perspectiveId
                """)
                .param("ids", itemIds.toArray(UUID[]::new))
                .param(PARAM_PERSPECTIVE_ID, linkPerspectiveId)
                .query((org.springframework.jdbc.core.RowCallbackHandler) rs -> linked.computeIfAbsent(rs.getObject(COL_ITEM_ID, UUID.class),
                        _ -> new java.util.ArrayList<>()).add(rs.getObject(COL_CONNECTED_ITEM_ID, UUID.class)));
        return linked;
    }

    @Override
    public List<LinkRef> linksOf(UUID itemId, UUID linkPerspectiveId) {
        return jdbcClient.sql("""
                SELECT rl.link_id AS link_id, ri_other.item_id AS connected_item_id
                FROM register_item ri_mine
                JOIN register_item_item_link_perspective rilp_mine  ON rilp_mine.register_item_id = ri_mine.id
                JOIN register_item_item_link                 rl          ON rl.id = rilp_mine.register_link_id AND rl.state = 'COMMITTED'
                JOIN register_item_item_link_perspective rilp_other ON rilp_other.register_link_id = rl.id AND rilp_other.id != rilp_mine.id
                JOIN register_item                 ri_other    ON ri_other.id = rilp_other.register_item_id
                WHERE ri_mine.item_id = :itemId AND ri_mine.state = 'COMMITTED'
                  AND rilp_mine.perspective_id = :perspectiveId
                """)
                .param(PARAM_ITEM_ID, itemId)
                .param(PARAM_PERSPECTIVE_ID, linkPerspectiveId)
                .query((rs, _) -> new LinkRef(rs.getObject(COL_LINK_ID, UUID.class), rs.getObject(COL_CONNECTED_ITEM_ID, UUID.class)))
                .list();
    }

    @Override
    public Map<UUID, Object> propertiesOfLink(UUID linkId) {
        UUID linkTypeId = findLinkTypeId(linkId).orElseThrow(() -> new IllegalArgumentException("Unknown link: " + linkId));
        return currentLinkPropertiesById(linkId, linkTypeId);
    }

    @Override
    public Map<UUID, Object> propertiesOfItem(UUID itemId) {
        UUID itemTypeId = findItemTypeId(itemId).orElseThrow(() -> new IllegalArgumentException("Unknown item: " + itemId));
        return currentPropertiesById(itemId, itemTypeId);
    }

    @Override
    public UUID currentStateId(UUID itemId, UUID stateMachineId) {
        return currentStateIds(itemId).get(stateMachineId);
    }

    @Override
    public List<RegisterLinkedItem> findLinksForItem(UUID itemId) {
        return jdbcClient.sql("""
                SELECT rl.link_id AS link_id, ri_other.item_id AS connected_item_id
                FROM register_item ri_mine
                JOIN register_item_item_link_perspective rilp_mine  ON rilp_mine.register_item_id = ri_mine.id
                JOIN register_item_item_link                 rl          ON rl.id = rilp_mine.register_link_id AND rl.state = 'COMMITTED'
                JOIN register_item_item_link_perspective rilp_other ON rilp_other.register_link_id = rl.id AND rilp_other.id != rilp_mine.id
                JOIN register_item                 ri_other    ON ri_other.id = rilp_other.register_item_id
                WHERE ri_mine.item_id = :itemId AND ri_mine.state = 'COMMITTED'
                """)
                .param(PARAM_ITEM_ID, itemId)
                .query((rs, _) -> new RegisterLinkedItem(
                        rs.getObject(COL_LINK_ID, UUID.class),
                        rs.getObject(COL_CONNECTED_ITEM_ID, UUID.class)))
                .list();
    }

    /**
     * Prefers this transaction's own staged (UNCOMMITTED) row for itemId over the existing committed one, so a link
     * create/update referencing an item concurrently staged in the same transaction resolves to the row that will
     * actually still exist after commit.
     */
    private UUID resolveRegisterItemId(UUID itemId, UUID transactionId) {
        Optional<UUID> staged = jdbcClient.sql("""
                SELECT id FROM register_item WHERE item_id = :itemId AND transaction_id = :transactionId AND state = 'UNCOMMITTED'
                """)
                .param(PARAM_ITEM_ID, itemId)
                .param(PARAM_TRANSACTION_ID, transactionId)
                .query(UUID.class)
                .optional();
        if (staged.isPresent()) return staged.get();

        return jdbcClient.sql("SELECT id FROM register_item WHERE item_id = :itemId AND state = 'COMMITTED'")
                .param(PARAM_ITEM_ID, itemId)
                .query(UUID.class)
                .single();
    }

    /**
     * Discards a prepared but uncommitted transaction's staged rows: with LedgerStoreWriter.abort(), what
     * LedgerRegisterCoordinator.abort() calls. Links go first: a staged link's perspective rows (removed with it) refer
     * to the staged items it joins.
     */
    @Override
    public void abort(UUID transactionId) {
        jdbcClient.sql("DELETE FROM register_item_item_link WHERE transaction_id = :transactionId AND state = 'UNCOMMITTED'")
                .param(PARAM_TRANSACTION_ID, transactionId)
                .update();
        jdbcClient.sql("DELETE FROM register_item WHERE transaction_id = :transactionId AND state = 'UNCOMMITTED'")
                .param(PARAM_TRANSACTION_ID, transactionId)
                .update();
    }

    private Map<String, Object> mergeProperties(Map<String, Object> current, Map<String, Object> diff) {
        Map<String, Object> merged = new HashMap<>(current);
        diff.forEach((key, value) -> {
            if (value == null) merged.remove(key);
            else merged.put(key, value);
        });
        return merged;
    }

    private String writeProperties(Map<String, Object> properties) {
        return objectMapper.writeValueAsString(properties);
    }

    /**
     * Property values keyed by id, as strings for JSON: names change, ids don't, so a register row means the same after
     * a rename. Names come back only when a response is assembled.
     */
    private Map<String, Object> keysToStrings(Map<UUID, Object> propertiesById) {
        Map<String, Object> byIdString = new HashMap<>();
        propertiesById.forEach((propertyId, value) -> byIdString.put(propertyId.toString(), value));
        return byIdString;
    }

    // The item's current state id per state machine it is participating in (empty for machines it
    // isn't in). Reads the committed register row's states JSONB, shape
    // { "<stateMachineId>": { "currentStateId": "<stateId>" } }.
    @Override
    public Map<UUID, UUID> currentStateIds(UUID itemId) {
        UUID itemTypeId = findItemTypeId(itemId).orElseThrow(() -> new IllegalArgumentException("Unknown item: " + itemId));
        String statesJson = jdbcClient.sql("""
                SELECT rt.states::text AS states
                FROM register_item ri
                JOIN %s rt ON rt.register_item_id = ri.id
                WHERE ri.item_id = :itemId AND ri.state = 'COMMITTED'
                """.formatted(tableNameFor(itemTypeId)))
                .param(PARAM_ITEM_ID, itemId)
                .query(String.class).optional().orElse("{}");
        Map<String, Object> byId = parseJson(objectMapper, statesJson, COL_STATES);
        Map<UUID, UUID> result = new HashMap<>();
        byId.forEach((smId, entry) -> {
            if (entry instanceof Map<?, ?> m && m.get(STATE_CURRENT_STATE_ID) != null) {
                result.put(UUID.fromString(smId), UUID.fromString(m.get(STATE_CURRENT_STATE_ID).toString()));
            }
        });
        return result;
    }

    // --- Schema change reactions ---
    //
    // Each item and link type has its own properties table, made when the type is defined and kept, with its data, when
    // it's removed. Traits have none: their properties are the item type's.

    @Override
    @EventListener
    public void onSchemaChange(SchemaChangeEvent event) {
        switch (event) {
            case SchemaChangeEvent.ItemTypeCreated e -> createItemTypeTable(e.itemTypeId());
            case SchemaChangeEvent.LinkTypeCreated e -> createLinkTypeTable(e.linkTypeId());
            // Item–binary links' tables are BinaryLinkRegister's.
            case SchemaChangeEvent.BinaryLinkTypeCreated _ -> { /* nothing */ }
            // Traits have no register-side table of their own (see above).
            case SchemaChangeEvent.TraitCreated _ -> { /* nothing */ }
        }
    }

    /**
     * Creates an item type's register table.
     *
     * @param itemTypeId the item type
     */
    public void createItemTypeTable(UUID itemTypeId) {
        String tableName = tableNameFor(itemTypeId);
        // States, by state machine id; each value an object, so fields can be added. Item types only.
        jdbcClient.sql("""
                CREATE TABLE %s (
                    register_item_id UUID PRIMARY KEY REFERENCES register_item(id) ON DELETE CASCADE,
                    properties       JSONB,
                    states           JSONB
                )
                """.formatted(tableName)).update();
        jdbcClient.sql("CREATE INDEX ON %s USING GIN (properties)".formatted(tableName)).update();
        jdbcClient.sql("CREATE INDEX ON %s USING GIN (states)".formatted(tableName)).update();
    }

    /**
     * Creates a link type's register table.
     *
     * @param linkTypeId the link type
     */
    public void createLinkTypeTable(UUID linkTypeId) {
        String tableName = linkTableNameFor(linkTypeId);
        jdbcClient.sql("""
                CREATE TABLE %s (
                    register_link_id UUID PRIMARY KEY REFERENCES register_item_item_link(id) ON DELETE CASCADE,
                    properties       JSONB
                )
                """.formatted(tableName)).update();
        jdbcClient.sql("CREATE INDEX ON %s USING GIN (properties)".formatted(tableName)).update();
    }
}

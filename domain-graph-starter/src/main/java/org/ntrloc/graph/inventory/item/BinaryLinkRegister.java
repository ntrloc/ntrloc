/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package org.ntrloc.graph.inventory.item;

import org.ntrloc.graph.configuration.schema.SchemaChangeEvent;
import org.ntrloc.graph.sql.JsonbProperties;
import org.ntrloc.graph.sql.SqlFragment;
import org.springframework.context.event.EventListener;
import org.springframework.jdbc.core.RowCallbackHandler;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.lang.Nullable;
import org.springframework.stereotype.Component;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.ObjectMapper;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.OffsetDateTime;
import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * The item–binary link register: register_item_binary_link, staged and committed as item links are, with each link
 * type's properties in its own table. A link is on its item's register record, which RegisterStore moves forward when
 * the item's record is replaced.
 */
@Component
public class BinaryLinkRegister implements BinaryLinkRegisterReader, BinaryLinkRegisterWriter {

    private static final String PARAM_PERSPECTIVE_ID = "perspectiveId";
    private static final String PARAM_BINARY_ID = "binaryId";
    private static final String PARAM_TYPES = "types";
    private static final String COL_LINK_ID = "link_id";
    private static final String COL_ITEM_ID = "item_id";

    private static final String PARAM_LINK_ID = "linkId";
    private static final String PARAM_TRANSACTION_ID = "transactionId";

    private final JdbcClient jdbcClient;
    private final ObjectMapper objectMapper;

    /**
     * Creates the register.
     *
     * @param jdbcClient runs the SQL
     * @param objectMapper writes and reads properties
     */
    public BinaryLinkRegister(JdbcClient jdbcClient, ObjectMapper objectMapper) {
        this.jdbcClient = jdbcClient;
        this.objectMapper = objectMapper;
    }

    /**
     * A link type's property table: the id without hyphens, to stay within Postgres's 63 characters.
     *
     * @param linkTypeId the link type
     * @return the table's name
     */
    public static String tableNameFor(UUID linkTypeId) {
        return "register_item_binary_link_" + linkTypeId.toString().replace("-", "");
    }

    @EventListener
    void onSchemaChange(SchemaChangeEvent event) {
        if (event instanceof SchemaChangeEvent.BinaryLinkTypeCreated e) {
            jdbcClient.sql("""
                    CREATE TABLE IF NOT EXISTS %s (
                        register_item_binary_link_id UUID PRIMARY KEY REFERENCES register_item_binary_link(id) ON DELETE CASCADE,
                        properties                   JSONB NOT NULL
                    )
                    """.formatted(tableNameFor(e.linkTypeId()))).update();
        }
    }

    // --- Reading ---

    @Override
    public Optional<BinaryLinkRegisterRecord> find(UUID linkId) {
        return committed("l.link_id = :linkId", Map.of(PARAM_LINK_ID, linkId)).stream().findFirst();
    }

    @Override
    public List<BinaryLinkRegisterRecord> ofItem(UUID itemId) {
        return committed("ri.item_id = :itemId", Map.of("itemId", itemId));
    }

    @Override
    public List<BinaryLinkRegisterRecord> follow(BinaryLinkQuery query) {
        if (query.itemIds().isEmpty()) return List.of();
        String properties = "lt.properties";
        SqlFragment filter = compile(query.filter(), properties, new AtomicInteger());
        String key = query.sort().propertyId() == null ? "l.created_date"
                : JsonbProperties.cast(JsonbProperties.text(properties, query.sort().propertyId()), query.sort().type());
        String order = key + (query.sort().descending() ? " DESC" : " ASC") + " NULLS LAST, l.link_id ASC";
        Map<String, Object> params = new HashMap<>(filter.params());
        params.put("itemIds", query.itemIds().toArray(UUID[]::new));
        params.put(PARAM_PERSPECTIVE_ID, query.perspectiveId());
        String limit = "";
        if (query.limit() != null) {
            limit = " WHERE found.position <= :limit";
            params.put("limit", query.limit());
        }
        return jdbcClient.sql("""
                        SELECT * FROM (
                            SELECT l.link_id, l.link_definition_id, l.perspective_id, ri.item_id, l.binary_id, l.created_date, l.created_by,
                                   lt.properties::text AS properties,
                                   ROW_NUMBER() OVER (PARTITION BY ri.item_id ORDER BY %s) AS position
                            FROM register_item_binary_link l
                            JOIN register_item ri ON ri.id = l.register_item_id
                            JOIN %s lt ON lt.register_item_binary_link_id = l.id
                            WHERE l.state = 'COMMITTED' AND ri.item_id = ANY(:itemIds) AND l.perspective_id = :perspectiveId AND %s
                        ) found%s
                        ORDER BY found.item_id, found.position
                        """.formatted(order, tableNameFor(query.linkTypeId()), filter.sql(), limit))
                .params(params)
                .query((rs, _) -> linkRecord(rs, byId(rs.getString("properties"))))
                .list();
    }

    @Override
    public LinkedItemsQuery.Page linkedItems(LinkedItemsQuery query) {
        if (query.itemTypeIds().isEmpty() || (query.readable() != null && query.readable().isEmpty())) {
            return new LinkedItemsQuery.Page(List.of(), 0);
        }
        StringBuilder where = new StringBuilder("""
                FROM register_item_binary_link l JOIN register_item ri ON ri.id = l.register_item_id
                WHERE l.state = 'COMMITTED' AND l.binary_id = :binaryId AND ri.item_type_id = ANY(:types)""");
        Map<String, Object> params = new HashMap<>();
        params.put(PARAM_BINARY_ID, query.binaryId());
        params.put(PARAM_TYPES, query.itemTypeIds().toArray(UUID[]::new));
        if (query.perspectiveIds() != null) {
            where.append(" AND l.perspective_id = ANY(:perspectiveIds)");
            params.put("perspectiveIds", query.perspectiveIds().toArray(UUID[]::new));
        }
        if (query.readable() != null) where.append(readableThrough(query.readable(), params));
        long total = jdbcClient.sql("SELECT count(*) " + where).params(params).query(Long.class).single();
        if (total == 0) return new LinkedItemsQuery.Page(List.of(), 0);
        params.put("offset", query.offset());
        params.put("limit", query.limit());
        List<LinkedItemsQuery.LinkedItem> items = jdbcClient.sql("SELECT l.link_id, ri.item_id, ri.item_type_id, l.perspective_id " + where
                        + " ORDER BY l.created_date, l.link_id LIMIT :limit OFFSET :offset")
                .params(params)
                .query((rs, _) -> new LinkedItemsQuery.LinkedItem(rs.getObject(COL_LINK_ID, UUID.class), rs.getObject(COL_ITEM_ID, UUID.class),
                        rs.getObject("item_type_id", UUID.class), rs.getObject("perspective_id", UUID.class)))
                .list();
        return new LinkedItemsQuery.Page(items, total);
    }

    // Walks the candidates newest first, a chunk at a time, keeping each binary the first (newest) time it's met, until
    // the page and one more are found or the candidates run out: reading about as many as the page holds, however many
    // there are. A binary met again later only fills in a holding item its newest candidate (an upload) lacks.
    @Override
    public AttachableBinariesQuery.Page attachable(AttachableBinariesQuery query) {
        if (query.binaryTypeIds() != null && query.binaryTypeIds().isEmpty()) return new AttachableBinariesQuery.Page(List.of(), false);
        int wanted = query.offset() + query.limit() + 1;
        int chunk = Math.max(2 * wanted, 100);
        Map<UUID, AttachableBinariesQuery.Found> found = new java.util.LinkedHashMap<>();
        Candidate last = null;
        while (found.size() < wanted) {
            List<Candidate> candidates = candidates(query, chunk, last);
            for (Candidate c : candidates) {
                found.merge(c.binaryId(), new AttachableBinariesQuery.Found(c.binaryId(), c.itemId(), c.linkId()),
                        (kept, older) -> kept.itemId() != null ? kept : new AttachableBinariesQuery.Found(kept.binaryId(), older.itemId(), older.linkId()));
            }
            if (candidates.size() < chunk) break;
            last = candidates.getLast();
        }
        List<AttachableBinariesQuery.Found> all = List.copyOf(found.values());
        int from = Math.min(query.offset(), all.size());
        int to = Math.min(query.offset() + query.limit(), all.size());
        return new AttachableBinariesQuery.Page(all.subList(from, to), all.size() > query.offset() + query.limit());
    }

    /**
     * One candidate: a binary held through a link the caller may see (link set), or uploaded by them; {@code at} when, and
     * {@code key} its tiebreak, the link record's or the binary's id.
     */
    private record Candidate(UUID binaryId, @Nullable UUID itemId, @Nullable UUID linkId, OffsetDateTime at, UUID key) {}

    /**
     * The next {@code chunk} candidates, newest first, after {@code last} (null: from the newest). Each source is read in its own
     * index order and only as far as the chunk.
     */
    private List<Candidate> candidates(AttachableBinariesQuery query, int chunk, @Nullable Candidate last) {
        Map<String, Object> params = new HashMap<>();
        params.put("chunk", chunk);
        String typed = "";
        if (query.binaryTypeIds() != null) {
            typed = " AND b.binary_type_id = ANY(:binaryTypes)";
            params.put("binaryTypes", query.binaryTypeIds().toArray(UUID[]::new));
        }
        String heldAfter = "";
        String uploadedAfter = "";
        if (last != null) {
            heldAfter = " AND (l.created_date, l.id) < (:lastAt, :lastKey)";
            uploadedAfter = " AND (b.created_at, b.id) < (:lastAt, :lastKey)";
            params.put("lastAt", last.at());
            params.put("lastKey", last.key());
        }
        List<String> sources = new java.util.ArrayList<>();
        boolean anyHeld = !query.itemTypeIds().isEmpty() && (query.readable() == null || !query.readable().isEmpty());
        if (anyHeld) {
            StringBuilder held = new StringBuilder("""
                    (SELECT l.binary_id, ri.item_id, l.link_id, l.created_date AS at, l.id AS key
                     FROM register_item_binary_link l JOIN register_item ri ON ri.id = l.register_item_id
                     JOIN register_binary b ON b.id = l.binary_id
                     WHERE l.state = 'COMMITTED' AND ri.item_type_id = ANY(:types)""");
            params.put(PARAM_TYPES, query.itemTypeIds().toArray(UUID[]::new));
            held.append(typed).append(heldAfter);
            if (query.readable() != null) held.append(readableThrough(query.readable(), params));
            held.append(" ORDER BY l.created_date DESC, l.id DESC LIMIT :chunk)");
            sources.add(held.toString());
        }
        sources.add("""
                (SELECT b.id AS binary_id, CAST(NULL AS uuid) AS item_id, CAST(NULL AS uuid) AS link_id, b.created_at AS at, b.id AS key
                 FROM register_binary b WHERE b.origin = 'PERSON' AND b.created_by = :uploadedBy""" + typed + uploadedAfter
                + " ORDER BY b.created_at DESC, b.id DESC LIMIT :chunk)");
        params.put("uploadedBy", query.uploadedBy());
        return jdbcClient.sql("SELECT * FROM (" + String.join(" UNION ALL ", sources) + ") c ORDER BY at DESC, key DESC LIMIT :chunk")
                .params(params)
                .query((rs, _) -> new Candidate(rs.getObject("binary_id", UUID.class), rs.getObject(COL_ITEM_ID, UUID.class),
                        rs.getObject(COL_LINK_ID, UUID.class), rs.getObject("at", OffsetDateTime.class), rs.getObject("key", UUID.class)))
                .list();
    }

    @Override
    public boolean mayAttach(UUID binaryId, Set<UUID> itemTypeIds, @Nullable Map<UUID, Set<UUID>> readable, UUID uploadedBy) {
        Map<String, Object> params = new HashMap<>();
        params.put(PARAM_BINARY_ID, binaryId);
        params.put("uploadedBy", uploadedBy);
        String held = "FALSE";
        if (!itemTypeIds.isEmpty() && (readable == null || !readable.isEmpty())) {
            params.put(PARAM_TYPES, itemTypeIds.toArray(UUID[]::new));
            held = """
                    EXISTS (SELECT 1 FROM register_item_binary_link l JOIN register_item ri ON ri.id = l.register_item_id
                            WHERE l.state = 'COMMITTED' AND l.binary_id = :binaryId AND ri.item_type_id = ANY(:types)"""
                    + (readable == null ? "" : readableThrough(readable, params)) + ")";
        }
        return Boolean.TRUE.equals(jdbcClient.sql("SELECT " + held
                        + " OR EXISTS (SELECT 1 FROM register_binary b WHERE b.id = :binaryId AND b.origin = 'PERSON' AND b.created_by = :uploadedBy)")
                .params(params).query(Boolean.class).single());
    }

    /**
     * Only links read through a perspective granted on one of their item's categories (category id to perspective ids).
     */
    private static String readableThrough(Map<UUID, Set<UUID>> readable, Map<String, Object> params) {
        List<UUID> categories = new java.util.ArrayList<>();
        List<UUID> perspectives = new java.util.ArrayList<>();
        readable.forEach((category, ids) -> ids.forEach(id -> {
            categories.add(category);
            perspectives.add(id);
        }));
        params.put("categories", categories.toArray(UUID[]::new));
        params.put("perspectives", perspectives.toArray(UUID[]::new));
        return """
                 AND EXISTS (SELECT 1 FROM register_item_category c
                             JOIN unnest(CAST(:categories AS uuid[]), CAST(:perspectives AS uuid[])) AS g(category_id, perspective_id)
                               ON g.category_id = c.category_id
                             WHERE c.register_item_id = ri.id AND g.perspective_id = l.perspective_id)""";
    }

    /** A boolean SQL expression over a link's properties document; an empty And is true and an empty Or false. */
    private static SqlFragment compile(BinaryLinkQuery.Condition condition, String properties, AtomicInteger params) {
        return switch (condition) {
            case BinaryLinkQuery.Condition.All _ -> new SqlFragment("TRUE", Map.of());
            case BinaryLinkQuery.Condition.And c -> JsonbProperties.join(c.conditions().stream().map(child -> compile(child, properties, params)).toList(),
                    " AND ", "TRUE");
            case BinaryLinkQuery.Condition.Or c -> JsonbProperties.join(c.conditions().stream().map(child -> compile(child, properties, params)).toList(),
                    " OR ", "FALSE");
            case BinaryLinkQuery.Condition.Not c -> {
                SqlFragment child = compile(c.condition(), properties, params);
                yield new SqlFragment("NOT (" + child.sql() + ")", child.params());
            }
            case BinaryLinkQuery.Condition.PropertyExists c -> JsonbProperties.exists(properties, c.propertyId());
            case BinaryLinkQuery.Condition.PropertyCompare c -> JsonbProperties.compare(properties, c.propertyId(), c.comparison(),
                    "cond_" + params.getAndIncrement(), c.value(), c.type());
        };
    }

    @Override
    public Map<UUID, Integer> counts(Collection<UUID> itemIds, UUID perspectiveId) {
        Map<UUID, Integer> counts = new HashMap<>();
        if (itemIds.isEmpty()) return counts;
        jdbcClient.sql("""
                SELECT ri.item_id, count(*) AS links FROM register_item_binary_link l JOIN register_item ri ON ri.id = l.register_item_id
                WHERE l.state = 'COMMITTED' AND l.perspective_id = :perspectiveId AND ri.item_id = ANY(:itemIds)
                GROUP BY ri.item_id
                """)
                .param(PARAM_PERSPECTIVE_ID, perspectiveId).param("itemIds", itemIds.toArray(UUID[]::new))
                .query((RowCallbackHandler) rs -> counts.put(rs.getObject(COL_ITEM_ID, UUID.class), rs.getInt("links")));
        return counts;
    }

    /** Committed links matching the condition (on l, the link, and ri, its item's record), with their properties. */
    private List<BinaryLinkRegisterRecord> committed(String condition, Map<String, Object> params) {
        return jdbcClient.sql("""
                SELECT l.id, l.link_id, l.link_definition_id, l.perspective_id, ri.item_id, l.binary_id, l.created_date, l.created_by
                FROM register_item_binary_link l JOIN register_item ri ON ri.id = l.register_item_id
                WHERE l.state = 'COMMITTED' AND %s ORDER BY l.created_date, l.link_id
                """.formatted(condition))
                .params(params)
                .query((rs, _) -> linkRecord(rs, propertiesOf(rs.getObject("link_definition_id", UUID.class), rs.getObject("id", UUID.class))))
                .list();
    }

    private static BinaryLinkRegisterRecord linkRecord(ResultSet rs, Map<UUID, Object> properties) throws SQLException {
        return new BinaryLinkRegisterRecord(rs.getObject(COL_LINK_ID, UUID.class), rs.getObject("link_definition_id", UUID.class),
                rs.getObject("perspective_id", UUID.class), rs.getObject(COL_ITEM_ID, UUID.class), rs.getObject("binary_id", UUID.class),
                properties, rs.getObject("created_date", OffsetDateTime.class), rs.getObject("created_by", UUID.class));
    }

    private Map<UUID, Object> propertiesOf(UUID linkTypeId, UUID registerLinkId) {
        return byId(jdbcClient.sql("SELECT properties::text FROM %s WHERE register_item_binary_link_id = :id".formatted(tableNameFor(linkTypeId)))
                .param("id", registerLinkId).query(String.class).optional().orElse("{}"));
    }

    private Map<UUID, Object> byId(String json) {
        Map<UUID, Object> byId = new HashMap<>();
        objectMapper.readValue(json, new TypeReference<Map<String, Object>>() {}).forEach((key, value) -> byId.put(UUID.fromString(key), value));
        return byId;
    }

    // --- Writing ---

    @Override
    public void stageCreate(UUID linkId, UUID linkTypeId, UUID perspectiveId, UUID itemId, UUID binaryId, Map<UUID, Object> properties,
                            StagingContext staging) {
        insert(new Staged(linkId, linkTypeId, perspectiveId, itemId, binaryId), stringKeys(properties), staging,
                staging.createdDate(), staging.actorUserId(), null, null);
    }

    @Override
    public void stageUpdate(UUID linkId, Map<UUID, Object> propertiesDiff, StagingContext staging) {
        BinaryLinkRegisterRecord current = find(linkId).orElseThrow(() -> new IllegalStateException("No binary link " + linkId));
        Map<String, Object> merged = stringKeys(current.properties());
        propertiesDiff.forEach((id, value) -> {
            if (value == null) merged.remove(id.toString());
            else merged.put(id.toString(), value);
        });
        insert(new Staged(linkId, current.linkTypeId(), current.perspectiveId(), current.itemId(), current.binaryId()), merged, staging,
                current.createdDate(), current.createdBy(), staging.createdDate(), staging.actorUserId());
    }

    private record Staged(UUID linkId, UUID linkTypeId, UUID perspectiveId, UUID itemId, UUID binaryId) {}

    /** The new version is on the item's record as this transaction has it: its staged one if the item changes too. */
    private void insert(Staged link, Map<String, Object> properties, StagingContext staging, OffsetDateTime createdDate, UUID createdBy,
                        @Nullable OffsetDateTime updatedDate, @Nullable UUID updatedBy) {
        UUID registerLinkId = jdbcClient.sql("""
                INSERT INTO register_item_binary_link (link_id, link_definition_id, perspective_id, register_item_id, binary_id, state,
                    transaction_id, created_date, created_by, updated_date, updated_by)
                SELECT :linkId, :linkTypeId, :perspectiveId, ri.id, :binaryId, 'UNCOMMITTED', :transactionId, :createdDate, :createdBy,
                    :updatedDate::timestamptz, :updatedBy::uuid
                FROM register_item ri
                WHERE ri.item_id = :itemId AND ((ri.state = 'UNCOMMITTED' AND ri.transaction_id = :transactionId) OR ri.state = 'COMMITTED')
                ORDER BY ri.state DESC LIMIT 1
                RETURNING id
                """)
                .param(PARAM_LINK_ID, link.linkId()).param("linkTypeId", link.linkTypeId()).param(PARAM_PERSPECTIVE_ID, link.perspectiveId())
                .param(PARAM_BINARY_ID, link.binaryId()).param(PARAM_TRANSACTION_ID, staging.transactionId())
                .param("createdDate", createdDate).param("createdBy", createdBy)
                .param("updatedDate", updatedDate).param("updatedBy", updatedBy).param("itemId", link.itemId())
                .query(UUID.class).single();
        jdbcClient.sql("INSERT INTO %s (register_item_binary_link_id, properties) VALUES (:id, CAST(:properties AS jsonb))"
                        .formatted(tableNameFor(link.linkTypeId())))
                .param("id", registerLinkId).param("properties", objectMapper.writeValueAsString(properties)).update();
    }

    @Override
    public void commit(UUID linkId, UUID transactionId, UUID commitId) {
        jdbcClient.sql("""
                DELETE FROM register_item_binary_link WHERE link_id = :linkId AND state = 'COMMITTED'
                """).param(PARAM_LINK_ID, linkId).update();
        jdbcClient.sql("""
                UPDATE register_item_binary_link SET state = 'COMMITTED', commit_id = :commitId
                WHERE link_id = :linkId AND transaction_id = :transactionId AND state = 'UNCOMMITTED'
                """)
                .param(PARAM_LINK_ID, linkId).param(PARAM_TRANSACTION_ID, transactionId).param("commitId", commitId).update();
    }

    @Override
    public void delete(UUID linkId) {
        jdbcClient.sql("DELETE FROM register_item_binary_link WHERE link_id = :linkId AND state = 'COMMITTED'")
                .param(PARAM_LINK_ID, linkId).update();
    }

    @Override
    public void abort(UUID transactionId) {
        jdbcClient.sql("DELETE FROM register_item_binary_link WHERE transaction_id = :transactionId AND state = 'UNCOMMITTED'")
                .param(PARAM_TRANSACTION_ID, transactionId).update();
    }

    private static Map<String, Object> stringKeys(Map<UUID, Object> byId) {
        Map<String, Object> byKey = new HashMap<>();
        byId.forEach((id, value) -> byKey.put(id.toString(), value));
        return byKey;
    }
}

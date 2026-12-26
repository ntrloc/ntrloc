/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package org.ntrloc.graph.inventory.binary;

import org.ntrloc.graph.inventory.binary.BinaryProjectionRecords.BinaryLinkProjectionRecord;
import org.ntrloc.graph.inventory.binary.BinaryProjectionRecords.BinaryProjectionRecord;
import org.ntrloc.graph.inventory.binary.ExplicitBinaryProjection.Condition;
import org.ntrloc.graph.inventory.binary.ExplicitBinaryProjection.LinkLevel;
import org.ntrloc.graph.inventory.binary.ExplicitBinaryProjection.Sort;
import org.ntrloc.graph.inventory.binary.ExplicitBinaryProjection.SortKey;
import org.ntrloc.graph.sql.JsonbProperties;
import org.ntrloc.graph.sql.SqlFragment;
import org.springframework.jdbc.core.RowCallbackHandler;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.ObjectMapper;

import java.time.Instant;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.stream.Collectors;

/**
 * Compiles an {@link ExplicitBinaryProjection} to SQL over the binary register and runs it: the binaries in scope of the
 * given types (a UNION ALL of their type tables, as cross-type item queries are), then each link level, a query per
 * level for all the binaries it starts from.
 */
@Component
public class BinaryQueryExecutor {

    private static final String PARAM_COND_PREFIX = "cond_";

    private final JdbcClient jdbcClient;
    private final ObjectMapper objectMapper;

    BinaryQueryExecutor(JdbcClient jdbcClient, ObjectMapper objectMapper) {
        this.jdbcClient = jdbcClient;
        this.objectMapper = objectMapper;
    }

    /** A binary with its known properties, before its links are followed. */
    private record Base(UUID id, UUID typeId, Map<UUID, Object> properties) {}

    /** One link as followed from a binary. */
    private record LinkFound(UUID sourceId, UUID linkId, Instant createdAt, UUID targetId, Map<UUID, Object> properties) {}

    /**
     * Runs a binary projection.
     *
     * @param projection the projection, resolved against the schema
     * @return the binaries found, and how many match in all
     */
    public BinaryProjectionRecords project(ExplicitBinaryProjection projection) {
        if (projection.scope().isEmpty() || projection.binaryTypeIds().isEmpty()) return new BinaryProjectionRecords(List.of(), 0);

        SqlFragment filter = compile(projection.filter(), "bt.properties", new AtomicInteger());
        String from = projection.binaryTypeIds().stream()
                .map(id -> "SELECT register_binary_id, properties FROM " + BinaryStore.typeTableName(id))
                .collect(Collectors.joining(" UNION ALL ", "FROM (", ") bt JOIN register_binary rb ON rb.id = bt.register_binary_id"));
        String where = " WHERE rb.id = ANY(:scope) AND " + filter.sql();
        Map<String, Object> params = new HashMap<>(filter.params());
        params.put("scope", projection.scope().toArray(UUID[]::new));

        long total = jdbcClient.sql("SELECT count(*) " + from + where).params(params).query(Long.class).single();
        if (total == 0) return new BinaryProjectionRecords(List.of(), 0);

        SqlFragment order = orderBy(projection.sort(), "bt.properties", "rb.id", "rb.created_at");
        params.putAll(order.params());
        params.put("limit", projection.page().limit());
        params.put("offset", projection.page().offset());
        List<Base> bases = jdbcClient.sql("SELECT rb.id, rb.binary_type_id, bt.properties::text AS properties " + from + where
                        + " ORDER BY " + order.sql() + " LIMIT :limit OFFSET :offset")
                .params(params)
                .query((rs, _) -> new Base(rs.getObject("id", UUID.class), rs.getObject("binary_type_id", UUID.class),
                        properties(rs.getString("properties"))))
                .list();
        return new BinaryProjectionRecords(withLinks(bases, projection.links()), total);
    }

    private List<BinaryProjectionRecord> withLinks(List<Base> bases, List<LinkLevel> levels) {
        Map<UUID, Map<String, List<BinaryLinkProjectionRecord>>> linksBySource = new HashMap<>();
        if (!bases.isEmpty()) {
            List<UUID> sourceIds = bases.stream().map(Base::id).distinct().toList();
            for (LinkLevel level : levels) {
                List<LinkFound> found = follow(sourceIds, level);
                Map<UUID, BinaryProjectionRecord> targets = withLinks(bases(found.stream().map(LinkFound::targetId).collect(
                        Collectors.toCollection(LinkedHashSet::new))), level.nested()).stream()
                        .collect(Collectors.toMap(BinaryProjectionRecord::binaryId, r -> r, (a, _) -> a));
                for (LinkFound link : found) {
                    linksBySource.computeIfAbsent(link.sourceId(), _ -> new LinkedHashMap<>())
                            .computeIfAbsent(level.name(), _ -> new ArrayList<>())
                            .add(new BinaryLinkProjectionRecord(link.linkId(), level.linkTypeId(), link.properties(), link.createdAt(),
                                    targets.get(link.targetId())));
                }
            }
        }
        return bases.stream()
                .map(b -> new BinaryProjectionRecord(b.id(), b.typeId(), b.properties(), linksBySource.getOrDefault(b.id(), Map.of())))
                .toList();
    }

    /** The level's links from each source, in its order, at most its limit from each (ROW_NUMBER per source). */
    private List<LinkFound> follow(List<UUID> sourceIds, LinkLevel level) {
        SqlFragment filter = compile(level.filter(), "lt.properties", new AtomicInteger());
        SqlFragment order = orderBy(level.sort(), "lt.properties", "rbl.id", "rbl.created_at");
        Map<String, Object> params = new HashMap<>(filter.params());
        params.putAll(order.params());
        params.put("sources", sourceIds.toArray(UUID[]::new));
        params.put("perspectiveId", level.perspectiveId());
        String limit = "";
        if (level.limit() != null) {
            limit = " WHERE found.position <= :limit";
            params.put("limit", level.limit());
        }
        return jdbcClient.sql("""
                        SELECT * FROM (
                            SELECT mine.register_binary_id AS source_id, rbl.id AS link_id, rbl.created_at,
                                   other.register_binary_id AS target_id, lt.properties::text AS properties,
                                   ROW_NUMBER() OVER (PARTITION BY mine.register_binary_id ORDER BY %s) AS position
                            FROM register_binary_binary_link_perspective mine
                            JOIN register_binary_binary_link rbl ON rbl.id = mine.register_binary_link_id
                            JOIN register_binary_binary_link_perspective other ON other.register_binary_link_id = rbl.id AND other.id <> mine.id
                            JOIN %s lt ON lt.register_binary_link_id = rbl.id
                            WHERE mine.register_binary_id = ANY(:sources) AND mine.perspective_id = :perspectiveId AND %s
                        ) found%s
                        ORDER BY found.source_id, found.position
                        """.formatted(order.sql(), BinaryBinaryLinkStore.linkTableName(level.linkTypeId()), filter.sql(), limit))
                .params(params)
                .query((rs, _) -> new LinkFound(rs.getObject("source_id", UUID.class), rs.getObject("link_id", UUID.class),
                        rs.getObject("created_at", OffsetDateTime.class).toInstant(), rs.getObject("target_id", UUID.class),
                        properties(rs.getString("properties"))))
                .list();
    }

    /** The binaries with these ids, with their known properties, read from each one's type table. */
    private List<Base> bases(Set<UUID> ids) {
        if (ids.isEmpty()) return List.of();
        Map<UUID, UUID> typeIds = new LinkedHashMap<>();
        jdbcClient.sql("SELECT id, binary_type_id FROM register_binary WHERE id = ANY(:ids)")
                .param("ids", ids.toArray(UUID[]::new))
                .query((RowCallbackHandler) rs -> typeIds.put(rs.getObject(1, UUID.class), rs.getObject(2, UUID.class)));
        Map<UUID, Map<UUID, Object>> properties = new HashMap<>();
        typeIds.entrySet().stream().collect(Collectors.groupingBy(Map.Entry::getValue, Collectors.mapping(Map.Entry::getKey, Collectors.toList())))
                .forEach((typeId, ofType) -> jdbcClient.sql("SELECT register_binary_id, properties::text FROM %s WHERE register_binary_id = ANY(:ids)"
                                .formatted(BinaryStore.typeTableName(typeId)))
                        .param("ids", ofType.toArray(UUID[]::new))
                        .query((RowCallbackHandler) rs -> properties.put(rs.getObject(1, UUID.class), properties(rs.getString(2)))));
        return ids.stream().filter(typeIds::containsKey)
                .map(id -> new Base(id, typeIds.get(id), properties.getOrDefault(id, Map.of())))
                .toList();
    }

    /** A boolean SQL expression over a properties document. An empty And is true and an empty Or is false. */
    private SqlFragment compile(Condition condition, String properties, AtomicInteger paramCounter) {
        return switch (condition) {
            case Condition.All _ -> new SqlFragment("TRUE", Map.of());
            case Condition.And c -> JsonbProperties.join(c.conditions().stream().map(child -> compile(child, properties, paramCounter)).toList(),
                    " AND ", "TRUE");
            case Condition.Or c -> JsonbProperties.join(c.conditions().stream().map(child -> compile(child, properties, paramCounter)).toList(),
                    " OR ", "FALSE");
            case Condition.Not c -> {
                SqlFragment child = compile(c.condition(), properties, paramCounter);
                yield new SqlFragment("NOT (" + child.sql() + ")", child.params());
            }
            case Condition.PropertyExists c -> JsonbProperties.exists(properties, c.propertyId());
            case Condition.PropertyCompare c -> JsonbProperties.compare(properties, c.propertyId(), c.comparison(),
                    PARAM_COND_PREFIX + paramCounter.getAndIncrement(), c.value(), c.type());
        };
    }

    /** The ORDER BY expressions (without ORDER BY): the key, nulls last, then the id. */
    private static SqlFragment orderBy(Sort sort, String properties, String id, String createdAt) {
        String expression = switch (sort.key()) {
            case SortKey.Column c -> switch (c) {
                case ID -> id;
                case CREATED_AT -> createdAt;
            };
            case SortKey.Property k -> JsonbProperties.cast(JsonbProperties.text(properties, k.propertyId()), k.type());
        };
        return new SqlFragment(expression + (sort.descending() ? " DESC" : " ASC") + " NULLS LAST, " + id + " ASC", Map.of());
    }

    private Map<UUID, Object> properties(String json) {
        Map<String, Object> byKey = objectMapper.readValue(json, new TypeReference<Map<String, Object>>() {});
        Map<UUID, Object> byId = new HashMap<>();
        byKey.forEach((key, value) -> byId.put(UUID.fromString(key), value));
        return byId;
    }
}

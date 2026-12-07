package org.ntrloc.graph.db.partition.register;

import org.ntrloc.graph.db.partition.register.ExplicitProjection.Access;
import org.ntrloc.graph.db.partition.register.ExplicitProjection.Comparison;
import org.ntrloc.graph.db.partition.register.ExplicitProjection.Condition;
import org.ntrloc.graph.db.partition.register.ExplicitProjection.LinkAccess;
import org.ntrloc.graph.db.partition.register.ExplicitProjection.LinkSelection;
import org.ntrloc.graph.db.partition.register.ExplicitProjection.Page;
import org.ntrloc.graph.db.partition.register.ExplicitProjection.Sort;
import org.ntrloc.graph.db.partition.register.ExplicitProjection.SortKey;
import org.ntrloc.graph.db.partition.register.ExplicitProjection.StateMachineFacet;
import org.ntrloc.graph.db.partition.register.ExplicitProjection.TermsFacet;
import org.ntrloc.graph.db.partition.register.ExplicitProjection.TermsFilter;
import org.ntrloc.graph.db.partition.register.ExplicitProjection.ValueType;
import org.ntrloc.graph.db.partition.register.CollectionProjectionResult.Audit;
import org.ntrloc.graph.db.partition.register.CollectionProjectionResult.Counts;
import org.ntrloc.graph.db.partition.register.CollectionProjectionResult.ItemProjectionResult;
import org.ntrloc.graph.db.partition.register.CollectionProjectionResult.LinkProjectionResult;
import org.ntrloc.graph.db.partition.register.CollectionProjectionResult.LinkStanding;
import org.ntrloc.graph.db.partition.register.CollectionProjectionResult.ValueCount;
import org.springframework.jdbc.core.RowCallbackHandler;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.lang.Nullable;
import org.springframework.stereotype.Component;
import tools.jackson.databind.ObjectMapper;

import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.stream.Collectors;

/**
 * Projects the register: an {@link ExplicitProjection}, already resolved to ids (ProjectionEngine resolves it), read
 * through the register's tables into a {@link CollectionProjectionResult}.
 */
@Component
public class RegisterQueryExecutor {

    private static final String STATE_CURRENT_STATE_ID = "currentStateId";
    private static final String PARAM_ITEM_TYPE_ID = "itemTypeId";
    private static final String COL_ITEM_ID = "item_id";
    private static final String COL_PROPERTIES = "properties";
    private static final String COL_STATES = "states";
    private static final String COL_CREATED_DATE = "created_date";
    private static final String COL_CREATED_BY = "created_by";
    private static final String COL_PERSPECTIVE_ID = "perspective_id";
    private static final String COL_CATEGORY_ID = "category_id";
    private static final String COL_BINARY_ID = "binary_id";
    private static final String COL_PROPERTY_ID = "property_id";
    private static final String COL_LINK_ID = "link_id";
    private static final String COL_REGISTER_ITEM_ID = "register_item_id";
    private static final String PARAM_HELD_ITEM_TYPE_IDS = "heldItemTypeIds";
    private static final String PARAM_CATEGORY_SANDBOX_ID = "categorySandboxId";
    private static final String AND_FALSE = "AND FALSE";
    private static final String PARAM_LIMIT = "limit";
    private static final String PARAM_COND_PREFIX = "cond_";

    private final JdbcClient jdbcClient;
    private final ObjectMapper objectMapper;

    public RegisterQueryExecutor(JdbcClient jdbcClient, ObjectMapper objectMapper) {
        this.jdbcClient = jdbcClient;
        this.objectMapper = objectMapper;
    }

    public CollectionProjectionResult project(ExplicitProjection projection) {
        List<UUID> itemTypeIds = List.copyOf(projection.itemTypeIds());
        Where where = new Where(filterClause(projection.filter()), t -> accessClause(projection.access(), t, projection.categories()));
        SqlFragment allTermsFilters = termsFiltersClause(projection.termsFilters());

        Counts counts = null;
        if (projection.count()) {
            long total = count(from(itemTypeIds, where, SqlFragment.empty()));
            long faceted = projection.termsFilters().isEmpty() ? total : count(from(itemTypeIds, where, allTermsFilters));
            counts = new Counts(total, faceted);
        }

        // Disjunctive: a facet is narrowed by every terms filter except its own property's, so a client
        // can see the other values it could switch to.
        Map<String, List<ValueCount>> termsFacetCounts = new LinkedHashMap<>();
        for (TermsFacet facet : projection.termsFacets()) {
            List<TermsFilter> others = projection.termsFilters().stream().filter(f -> !f.propertyId().equals(facet.propertyId())).toList();
            termsFacetCounts.put(facet.key(), termsFacet(from(itemTypeIds, where, termsFiltersClause(others)), facet.propertyId()));
        }
        Map<String, List<ValueCount>> stateMachineFacetCounts = new LinkedHashMap<>();
        for (StateMachineFacet facet : projection.stateMachineFacets()) {
            stateMachineFacetCounts.put(facet.key(), stateMachineFacet(from(itemTypeIds, where, SqlFragment.empty()), facet.stateMachineId()));
        }

        List<ItemProjectionResult> items = counts != null && counts.faceted() == 0 ? List.of()
                : selectItems(from(itemTypeIds, where, allTermsFilters), projection.sort(), projection.page());
        return new CollectionProjectionResult(withDetails(items, projection.links(), projection.linkAccess(), projection.categories()), counts, termsFacetCounts,
                stateMachineFacetCounts);
    }

    // Adds each item's categories, binary ids and selected links: one batched query apiece per level of
    // items, never one per item.
    private List<ItemProjectionResult> withDetails(List<ItemProjectionResult> items, LinkSelection links, LinkAccess linkAccess, CategorySource categories) {
        if (items.isEmpty()) return items;
        List<UUID> ids = items.stream().map(ItemProjectionResult::registerItemId).distinct().toList();
        Map<UUID, Set<UUID>> categoryIds = categoryIds(ids, categories);
        Map<UUID, Map<UUID, UUID>> binaryIds = binaryIds(ids);
        Map<UUID, Map<UUID, List<LinkProjectionResult>>> linksBySource = links.isNone() ? Map.of() : links(ids, links, linkAccess, categories);
        return items.stream()
                .map(r -> new ItemProjectionResult(r.registerItemId(), r.itemId(), r.itemTypeId(), r.properties(), r.currentStateIds(), r.audit(),
                        categoryIds.getOrDefault(r.registerItemId(), Set.of()),
                        binaryIds.getOrDefault(r.registerItemId(), Map.of()),
                        linksBySource.getOrDefault(r.registerItemId(), Map.of())))
                .toList();
    }

    private Map<UUID, Set<UUID>> categoryIds(List<UUID> registerItemIds, CategorySource categories) {
        if (!(categories instanceof CategorySource.Sandbox sandbox) || !sandbox.holdsAny()) {
            return jdbcClient.sql("SELECT register_item_id, category_id FROM register_item_category WHERE register_item_id IN (:ids)")
                    .param("ids", registerItemIds)
                    .query((rs, _) -> Map.entry(rs.getObject(COL_REGISTER_ITEM_ID, UUID.class), rs.getObject(COL_CATEGORY_ID, UUID.class)))
                    .list().stream()
                    .collect(Collectors.groupingBy(Map.Entry::getKey, Collectors.mapping(Map.Entry::getValue, Collectors.toSet())));
        }
        return jdbcClient.sql("""
                SELECT ri.id AS register_item_id, c.category_id FROM register_item ri
                JOIN register_item_category c ON c.register_item_id = ri.id
                WHERE ri.id IN (:ids) AND ri.item_type_id NOT IN (:heldItemTypeIds)
                UNION ALL
                SELECT ri.id AS register_item_id, s.category_id FROM register_item ri
                JOIN sandbox_item_category s ON s.sandbox_id = :categorySandboxId AND s.item_id = ri.item_id
                WHERE ri.id IN (:ids) AND ri.item_type_id IN (:heldItemTypeIds)
                """)
                .param("ids", registerItemIds)
                .param(PARAM_HELD_ITEM_TYPE_IDS, sandbox.heldItemTypeIds())
                .param(PARAM_CATEGORY_SANDBOX_ID, sandbox.sandboxId())
                .query((rs, _) -> Map.entry(rs.getObject(COL_REGISTER_ITEM_ID, UUID.class), rs.getObject(COL_CATEGORY_ID, UUID.class)))
                .list().stream()
                .collect(Collectors.groupingBy(Map.Entry::getKey, Collectors.mapping(Map.Entry::getValue, Collectors.toSet())));
    }

    private Map<UUID, Map<UUID, UUID>> binaryIds(List<UUID> registerItemIds) {
        Map<UUID, Map<UUID, UUID>> result = new HashMap<>();
        jdbcClient.sql("SELECT register_item_id, property_id, binary_id FROM register_binary_property WHERE register_item_id IN (:ids)")
                .param("ids", registerItemIds)
                .query((RowCallbackHandler) rs -> result.computeIfAbsent(rs.getObject(COL_REGISTER_ITEM_ID, UUID.class), k -> new HashMap<>())
                        .put(rs.getObject(COL_PROPERTY_ID, UUID.class), rs.getObject(COL_BINARY_ID, UUID.class)));
        return result;
    }

    private record LinkHeader(UUID sourceRegisterItemId, UUID perspectiveId, UUID registerLinkId, UUID linkId, UUID linkTypeId, Audit linkAudit,
                              UUID targetRegisterItemId, UUID targetItemId, UUID targetItemTypeId, Audit targetAudit,
                              @Nullable LinkStanding standing) {}

    private record PropertiesAndStates(Map<UUID, Object> properties, Map<UUID, UUID> currentStateIds) {}

    // The visible links from these source items through the selected perspectives, with each target's
    // own row and, through each perspective the selection nests under, the target's own links.
    private Map<UUID, Map<UUID, List<LinkProjectionResult>>> links(List<UUID> sourceIds, LinkSelection selection, LinkAccess access, CategorySource categories) {
        SqlFragment visibility = linkVisibility(access, categories);
        Map<String, Object> params = new HashMap<>(visibility.params());
        params.put("sourceIds", sourceIds);
        String perspectiveFilter = "";
        if (selection.perspectiveIds() != null) {
            perspectiveFilter = "AND rilp_mine.perspective_id IN (:perspectiveIds)";
            params.put("perspectiveIds", selection.perspectiveIds());
        }
        // Each link's standing, when asked, from the link conformance register and its link type's latest revision.
        String standingColumns = selection.standings() ? """
                       , rlc.revision AS link_revision,
                       (SELECT MAX(sr.revision) FROM schema_structural_revision sr WHERE sr.link_type_id = rl.link_definition_id) AS link_latest
                """ : "";
        String standingJoin = selection.standings() ? "LEFT JOIN register_link_conformance rlc ON rlc.link_id = rl.link_id" : "";
        // Every row involved is COMMITTED -- the source, the link and the target -- stated for each
        // rather than left to hold through how commits repoint perspective rows.
        List<LinkHeader> headers = jdbcClient.sql("""
                SELECT rilp_mine.register_item_id AS source_register_item_id, rilp_mine.perspective_id,
                       rl.id AS register_link_id, rl.link_id, rl.link_definition_id,
                       rl.created_date AS link_created_date, rl.created_by AS link_created_by,
                       rl.updated_date AS link_updated_date, rl.updated_by AS link_updated_by,
                       ri_other.id AS target_register_item_id, ri_other.item_id AS target_item_id, ri_other.item_type_id AS target_item_type_id,
                       ri_other.created_date AS target_created_date, ri_other.created_by AS target_created_by,
                       ri_other.updated_date AS target_updated_date, ri_other.updated_by AS target_updated_by
                       %s
                FROM register_item ri_mine
                JOIN register_item_link_perspective rilp_mine  ON rilp_mine.register_item_id = ri_mine.id
                JOIN register_link                  rl         ON rl.id = rilp_mine.register_link_id AND rl.state = 'COMMITTED'
                JOIN register_item_link_perspective rilp_other ON rilp_other.register_link_id = rl.id AND rilp_other.id != rilp_mine.id
                JOIN register_item                  ri_other   ON ri_other.id = rilp_other.register_item_id AND ri_other.state = 'COMMITTED'
                %s
                WHERE ri_mine.id IN (:sourceIds)
                  AND ri_mine.state = 'COMMITTED'
                  %s
                  %s
                """.formatted(standingColumns, standingJoin, perspectiveFilter, visibility.sql()))
                .params(params)
                .query((rs, _) -> new LinkHeader(
                        rs.getObject("source_register_item_id", UUID.class), rs.getObject(COL_PERSPECTIVE_ID, UUID.class),
                        rs.getObject("register_link_id", UUID.class), rs.getObject(COL_LINK_ID, UUID.class), rs.getObject("link_definition_id", UUID.class),
                        new Audit(rs.getObject("link_created_date", OffsetDateTime.class), rs.getObject("link_created_by", UUID.class),
                                rs.getObject("link_updated_date", OffsetDateTime.class), rs.getObject("link_updated_by", UUID.class)),
                        rs.getObject("target_register_item_id", UUID.class), rs.getObject("target_item_id", UUID.class),
                        rs.getObject("target_item_type_id", UUID.class),
                        new Audit(rs.getObject("target_created_date", OffsetDateTime.class), rs.getObject("target_created_by", UUID.class),
                                rs.getObject("target_updated_date", OffsetDateTime.class), rs.getObject("target_updated_by", UUID.class)),
                        selection.standings() ? standing(rs.getObject("link_revision", Integer.class), rs.getObject("link_latest", Integer.class)) : null))
                .list();
        if (headers.isEmpty()) return Map.of();

        Map<UUID, PropertiesAndStates> targets = targetPropertiesAndStates(headers);
        Map<UUID, Map<UUID, Object>> linkProperties = linkProperties(headers);
        List<UUID> targetIds = headers.stream().map(LinkHeader::targetRegisterItemId).distinct().toList();
        Map<UUID, Set<UUID>> targetCategoryIds = categoryIds(targetIds, categories);
        Map<UUID, Map<UUID, UUID>> targetBinaryIds = binaryIds(targetIds);

        Map<UUID, Map<UUID, Map<UUID, List<LinkProjectionResult>>>> nestedByPerspective = new HashMap<>();
        headers.stream().collect(Collectors.groupingBy(LinkHeader::perspectiveId)).forEach((perspectiveId, perspectiveHeaders) -> {
            LinkSelection nested = selection.nested().get(perspectiveId);
            if (nested != null && !nested.isNone()) {
                nestedByPerspective.put(perspectiveId, links(
                        perspectiveHeaders.stream().map(LinkHeader::targetRegisterItemId).distinct().toList(), nested, access, categories));
            }
        });

        Map<UUID, Map<UUID, List<LinkProjectionResult>>> result = new LinkedHashMap<>();
        for (LinkHeader h : headers) {
            PropertiesAndStates target = targets.getOrDefault(h.targetRegisterItemId(), new PropertiesAndStates(Map.of(), Map.of()));
            ItemProjectionResult targetRow = new ItemProjectionResult(h.targetRegisterItemId(), h.targetItemId(), h.targetItemTypeId(),
                    target.properties(), target.currentStateIds(), h.targetAudit(),
                    targetCategoryIds.getOrDefault(h.targetRegisterItemId(), Set.of()),
                    targetBinaryIds.getOrDefault(h.targetRegisterItemId(), Map.of()),
                    nestedByPerspective.getOrDefault(h.perspectiveId(), Map.of()).getOrDefault(h.targetRegisterItemId(), Map.of()));
            result.computeIfAbsent(h.sourceRegisterItemId(), k -> new LinkedHashMap<>())
                    .computeIfAbsent(h.perspectiveId(), k -> new ArrayList<>())
                    .add(new LinkProjectionResult(h.linkId(), h.registerLinkId(), h.linkTypeId(), h.perspectiveId(),
                            linkProperties.getOrDefault(h.registerLinkId(), Map.of()), h.linkAudit(), targetRow, h.standing()));
        }
        return result;
    }

    @Nullable
    private static LinkStanding standing(@Nullable Integer revision, @Nullable Integer latest) {
        return revision == null || latest == null ? null : new LinkStanding(revision, latest);
    }

    // Each target's properties and states, one query per target item type (each its own table).
    private Map<UUID, PropertiesAndStates> targetPropertiesAndStates(List<LinkHeader> headers) {
        Map<UUID, PropertiesAndStates> result = new HashMap<>();
        headers.stream().collect(Collectors.groupingBy(LinkHeader::targetItemTypeId,
                        Collectors.mapping(LinkHeader::targetRegisterItemId, Collectors.toSet())))
                .forEach((itemTypeId, ids) -> jdbcClient.sql(
                                "SELECT register_item_id, properties::text AS properties, states::text AS states FROM "
                                        + RegisterStore.tableNameFor(itemTypeId) + " WHERE register_item_id IN (:ids)")
                        .param("ids", ids)
                        .query((RowCallbackHandler) rs -> result.put(rs.getObject(COL_REGISTER_ITEM_ID, UUID.class), new PropertiesAndStates(
                                propertiesById(rs.getString(COL_PROPERTIES)), currentStateIdsOf(rs.getString(COL_STATES))))));
        return result;
    }

    // Each link's own properties, one query per link type (each its own table).
    private Map<UUID, Map<UUID, Object>> linkProperties(List<LinkHeader> headers) {
        Map<UUID, Map<UUID, Object>> result = new HashMap<>();
        headers.stream().collect(Collectors.groupingBy(LinkHeader::linkTypeId,
                        Collectors.mapping(LinkHeader::registerLinkId, Collectors.toSet())))
                .forEach((linkTypeId, ids) -> jdbcClient.sql(
                                "SELECT register_link_id, properties::text AS properties FROM " + RegisterStore.linkTableNameFor(linkTypeId)
                                        + " WHERE register_link_id IN (:ids)")
                        .param("ids", ids)
                        .query((RowCallbackHandler) rs -> result.put(rs.getObject("register_link_id", UUID.class),
                                propertiesById(rs.getString(COL_PROPERTIES)))));
        return result;
    }

    // LinkAccess as "AND ..." clauses over the link query's aliases: ri_mine (source item), rilp_mine
    // (the perspective followed) and ri_other (target item). An item of a type the sandbox holds is judged by the
    // sandbox's categories.
    private SqlFragment linkVisibility(LinkAccess access, CategorySource categories) {
        return switch (access) {
            case LinkAccess.Unrestricted _ -> SqlFragment.empty();
            case LinkAccess.Granted g -> {
                List<String> clauses = new ArrayList<>();
                Map<String, Object> params = new HashMap<>();
                List<String> pairs = new ArrayList<>();
                g.readablePerspectiveIdsBySourceCategory().forEach((categoryId, perspectiveIds) -> perspectiveIds.forEach(perspectiveId -> {
                    int i = pairs.size();
                    pairs.add("(:linkReadCategory_" + i + ", :linkReadPerspective_" + i + ")");
                    params.put("linkReadCategory_" + i, categoryId);
                    params.put("linkReadPerspective_" + i, perspectiveId);
                }));
                String pairList = String.join(", ", pairs);
                String liveSource = "EXISTS (SELECT 1 FROM register_item_category source_category WHERE source_category.register_item_id = ri_mine.id"
                        + " AND (source_category.category_id, rilp_mine.perspective_id) IN (" + pairList + "))";
                if (pairs.isEmpty()) {
                    clauses.add(AND_FALSE);
                } else if (categories instanceof CategorySource.Sandbox sandbox && sandbox.holdsAny()) {
                    clauses.add("AND ((ri_mine.item_type_id NOT IN (:heldItemTypeIds) AND " + liveSource + ")"
                            + " OR (ri_mine.item_type_id IN (:heldItemTypeIds) AND EXISTS (SELECT 1 FROM sandbox_item_category source_category"
                            + " WHERE source_category.sandbox_id = :categorySandboxId AND source_category.item_id = ri_mine.item_id"
                            + " AND (source_category.category_id, rilp_mine.perspective_id) IN (" + pairList + "))))");
                    params.put(PARAM_HELD_ITEM_TYPE_IDS, sandbox.heldItemTypeIds());
                    params.put(PARAM_CATEGORY_SANDBOX_ID, sandbox.sandboxId());
                } else {
                    clauses.add("AND " + liveSource);
                }
                if (g.readableTargetItemTypeIds().isEmpty()) {
                    clauses.add(AND_FALSE);
                } else {
                    clauses.add("AND ri_other.item_type_id IN (:readableTargetItemTypeIds)");
                    params.put("readableTargetItemTypeIds", g.readableTargetItemTypeIds());
                }
                String liveTarget = "ri_other.id IN (SELECT register_item_id FROM register_item_category WHERE category_id IN (:targetItemReadCategoryIds))";
                if (g.targetItemReadCategoryIds().isEmpty()) {
                    clauses.add(AND_FALSE);
                } else if (categories instanceof CategorySource.Sandbox sandbox && sandbox.holdsAny()) {
                    clauses.add("AND ((ri_other.item_type_id NOT IN (:heldItemTypeIds) AND " + liveTarget + ")"
                            + " OR (ri_other.item_type_id IN (:heldItemTypeIds) AND ri_other.item_id IN (SELECT item_id FROM sandbox_item_category"
                            + " WHERE sandbox_id = :categorySandboxId AND category_id IN (:targetItemReadCategoryIds))))");
                    params.put("targetItemReadCategoryIds", g.targetItemReadCategoryIds());
                    params.put(PARAM_HELD_ITEM_TYPE_IDS, sandbox.heldItemTypeIds());
                    params.put(PARAM_CATEGORY_SANDBOX_ID, sandbox.sandboxId());
                } else {
                    clauses.add("AND " + liveTarget);
                    params.put("targetItemReadCategoryIds", g.targetItemReadCategoryIds());
                }
                yield new SqlFragment(String.join(" ", clauses), params);
            }
        };
    }

    // The committed rows of the given item types that pass the filter, the type's access and `extra` (all written over
    // ri and rt), as the text after FROM plus the aliases to read them through. One type reads its table directly;
    // several are a UNION ALL of one branch per type (each its own table, and its own access), read through "combined".
    private record FromClause(SqlFragment sql, Columns columns) {}

    // A query's filter, and its access per item type (which table a type's categories are read from).
    private record Where(SqlFragment filter, java.util.function.Function<UUID, SqlFragment> access) {
        SqlFragment filterFor(UUID itemTypeId, SqlFragment extra) {
            return combine(filter, access.apply(itemTypeId), extra);
        }
    }

    private FromClause from(List<UUID> itemTypeIds, Where where, SqlFragment extra) {
        if (itemTypeIds.size() == 1) {
            SqlFragment filterFor = where.filterFor(itemTypeIds.getFirst(), extra);
            Map<String, Object> params = new HashMap<>(filterFor.params());
            params.put(PARAM_ITEM_TYPE_ID, itemTypeIds.getFirst());
            return new FromClause(new SqlFragment("""
                    register_item ri
                    JOIN %s rt ON rt.register_item_id = ri.id
                    WHERE ri.item_type_id = :itemTypeId
                      AND ri.state = 'COMMITTED'
                      %s
                    """.formatted(RegisterStore.tableNameFor(itemTypeIds.getFirst()), filterFor.sql()), params), Columns.SINGLE_TYPE);
        }
        List<String> branches = new ArrayList<>();
        Map<String, Object> params = new HashMap<>();
        for (int i = 0; i < itemTypeIds.size(); i++) {
            SqlFragment filterFor = where.filterFor(itemTypeIds.get(i), extra);
            params.putAll(filterFor.params());
            String typeParam = "branchType_" + i;
            params.put(typeParam, itemTypeIds.get(i));
            branches.add("""
                    SELECT ri.id AS register_item_id, ri.item_id, ri.item_type_id,
                           rt.properties AS properties, rt.states AS states,
                           ri.created_date AS created_date, ri.created_by AS created_by,
                           ri.updated_date AS updated_date, ri.updated_by AS updated_by, ri.state AS visibility_state
                    FROM register_item ri
                    JOIN %s rt ON rt.register_item_id = ri.id
                    WHERE ri.item_type_id = :%s
                      AND ri.state = 'COMMITTED'
                      %s
                    """.formatted(RegisterStore.tableNameFor(itemTypeIds.get(i)), typeParam, filterFor.sql()));
        }
        return new FromClause(new SqlFragment("(" + String.join(" UNION ALL ", branches) + ") combined", params), Columns.COMBINED);
    }

    private List<ItemProjectionResult> selectItems(FromClause from, ExplicitProjection.Sort sort, @Nullable Page page) {
        Columns a = from.columns();
        SqlFragment orderBy = orderByClause(sort, a);
        return jdbcClient.sql("""
                SELECT %s AS register_item_id, %s AS item_id, %s AS item_type_id,
                       %s::text AS properties, %s::text AS states,
                       %screated_date AS created_date, %screated_by AS created_by,
                       %supdated_date AS updated_date, %supdated_by AS updated_by
                FROM %s
                %s
                %s
                """.formatted(a.registerItemId, a.itemId, a.itemTypeId, a.properties, a.states,
                        a.auditPrefix, a.auditPrefix, a.auditPrefix, a.auditPrefix,
                        from.sql().sql(), orderBy.sql(), page == null ? "" : "LIMIT :limit OFFSET :offset"))
                .params(from.sql().params())
                .params(orderBy.params())
                .params(page == null ? Map.of() : Map.of(PARAM_LIMIT, page.limit(), "offset", page.offset()))
                .query((rs, _) -> new ItemProjectionResult(
                        rs.getObject(COL_REGISTER_ITEM_ID, UUID.class),
                        rs.getObject(COL_ITEM_ID, UUID.class),
                        rs.getObject("item_type_id", UUID.class),
                        propertiesById(rs.getString(COL_PROPERTIES)),
                        currentStateIdsOf(rs.getString(COL_STATES)),
                        new Audit(rs.getObject(COL_CREATED_DATE, OffsetDateTime.class), rs.getObject(COL_CREATED_BY, UUID.class),
                                rs.getObject("updated_date", OffsetDateTime.class), rs.getObject("updated_by", UUID.class)),
                        Set.of(), Map.of(), Map.of()))
                .list();
    }

    private long count(FromClause from) {
        return jdbcClient.sql("SELECT COUNT(*) FROM " + from.sql().sql())
                .params(from.sql().params())
                .query(Long.class)
                .single();
    }

    private List<ValueCount> termsFacet(FromClause from, UUID propertyId) {
        String value = from.columns().properties + "->>'" + propertyId + "'";
        return jdbcClient.sql("""
                SELECT %1$s AS value, COUNT(*) AS count
                FROM %2$s
                GROUP BY %1$s
                ORDER BY count DESC, value ASC NULLS LAST
                """.formatted(value, from.sql().sql()))
                .params(from.sql().params())
                .query((rs, _) -> new ValueCount(rs.getString("value"), rs.getLong("count")))
                .list();
    }

    private List<ValueCount> stateMachineFacet(FromClause from, UUID stateMachineId) {
        String value = "(" + from.columns().states + "::jsonb)->'" + stateMachineId + "'->>'" + STATE_CURRENT_STATE_ID + "'";
        return jdbcClient.sql("""
                SELECT %1$s AS value, COUNT(*) AS count
                FROM %2$s
                GROUP BY %1$s
                """.formatted(value, from.sql().sql()))
                .params(from.sql().params())
                .query((rs, _) -> new ValueCount(rs.getString("value"), rs.getLong("count")))
                .list();
    }

    // Every terms filter as "AND (...)" clauses over rt.
    private SqlFragment termsFiltersClause(Collection<TermsFilter> filters) {
        List<SqlFragment> clauses = new ArrayList<>();
        int i = 0;
        for (TermsFilter filter : filters) {
            if (filter.values().isEmpty() && !filter.includeNull()) continue;
            String value = "rt.properties->>'" + filter.propertyId() + "'";
            List<String> alternatives = new ArrayList<>();
            Map<String, Object> params = new HashMap<>();
            if (!filter.values().isEmpty()) {
                String param = "terms_" + i++;
                alternatives.add(value + " IN (:" + param + ")");
                params.put(param, filter.values());
            }
            if (filter.includeNull()) alternatives.add(value + " IS NULL");
            clauses.add(new SqlFragment("AND (" + String.join(" OR ", alternatives) + ")", params));
        }
        return combine(clauses.toArray(SqlFragment[]::new));
    }

    private static SqlFragment combine(SqlFragment... fragments) {
        List<String> sql = new ArrayList<>();
        Map<String, Object> params = new HashMap<>();
        for (SqlFragment f : fragments) {
            if (!f.sql().isBlank()) sql.add(f.sql());
            params.putAll(f.params());
        }
        return new SqlFragment(String.join(" ", sql), params);
    }

    // The filter as an "AND ..." clause (or nothing), over the aliases ri (register_item) and rt (the item type's
    // properties table).
    private SqlFragment filterClause(Condition filter) {
        if (filter == Condition.All.INSTANCE) return SqlFragment.empty();
        SqlFragment condition = compile(filter, new AtomicInteger());
        return new SqlFragment("AND " + condition.sql(), condition.params());
    }

    // Access to the type's rows as an "AND ..." clause (or nothing), over ri: by live's categories, or by the
    // sandbox's for a type it holds.
    private static SqlFragment accessClause(Access access, UUID itemTypeId, CategorySource categories) {
        return switch (access) {
            case Access.Unrestricted _ -> SqlFragment.empty();
            case Access.AnyCategory a when a.categoryIds().isEmpty() -> new SqlFragment(AND_FALSE, Map.of());
            case Access.AnyCategory a when categories instanceof CategorySource.Sandbox sandbox && sandbox.holds(itemTypeId) -> new SqlFragment(
                    "AND ri.item_id IN (SELECT item_id FROM sandbox_item_category"
                            + " WHERE sandbox_id = :categorySandboxId AND category_id IN (:accessCategoryIds))",
                    Map.of(PARAM_CATEGORY_SANDBOX_ID, sandbox.sandboxId(), "accessCategoryIds", a.categoryIds()));
            case Access.AnyCategory a -> new SqlFragment(
                    "AND ri.id IN (SELECT register_item_id FROM register_item_category WHERE category_id IN (:accessCategoryIds))",
                    Map.of("accessCategoryIds", a.categoryIds()));
        };
    }

    // A boolean SQL expression. An empty And is true and an empty Or is false, as in logic.
    private SqlFragment compile(Condition condition, AtomicInteger paramCounter) {
        return switch (condition) {
            case Condition.All _ -> new SqlFragment("TRUE", Map.of());
            case Condition.ItemIdIs c -> {
                String param = PARAM_COND_PREFIX + paramCounter.getAndIncrement();
                yield new SqlFragment("ri.item_id = :" + param, Map.of(param, c.itemId()));
            }
            case Condition.And c -> join(c.conditions(), " AND ", "TRUE", paramCounter);
            case Condition.Or c -> join(c.conditions(), " OR ", "FALSE", paramCounter);
            case Condition.Not c -> {
                SqlFragment child = compile(c.condition(), paramCounter);
                yield new SqlFragment("NOT (" + child.sql() + ")", child.params());
            }
            case Condition.PropertyExists c -> new SqlFragment("jsonb_exists(rt.properties::jsonb, '" + c.propertyId() + "')", Map.of());
            case Condition.PropertyCompare c when c.mayHoldList() -> {
                String param = PARAM_COND_PREFIX + paramCounter.getAndIncrement();
                String value = "(rt.properties::jsonb)->'" + c.propertyId() + "'";
                String elements = "EXISTS (SELECT 1 FROM jsonb_array_elements_text(" + value + ") e(v) WHERE e.v ";
                String inList = c.comparison() == Comparison.NOT_EQUALS ? "NOT " + elements + "= :" + param + ")"
                        : elements + sqlOperator(c.comparison()) + " :" + param + ")";
                yield new SqlFragment("CASE WHEN jsonb_typeof(" + value + ") = 'array' THEN " + inList
                        + " ELSE (rt.properties::jsonb)->>'" + c.propertyId() + "' " + sqlOperator(c.comparison()) + " :" + param + " END",
                        Map.of(param, c.value()));
            }
            case Condition.PropertyCompare c -> {
                String param = PARAM_COND_PREFIX + paramCounter.getAndIncrement();
                yield new SqlFragment("(rt.properties::jsonb)->>'" + c.propertyId() + "' " + sqlOperator(c.comparison()) + " :" + param,
                        Map.of(param, c.value()));
            }
            case Condition.InState c -> new SqlFragment(
                    "(rt.states::jsonb)->'" + c.stateMachineId() + "'->>'" + STATE_CURRENT_STATE_ID + "' = '" + c.stateId() + "'", Map.of());
        };
    }

    private SqlFragment join(List<Condition> conditions, String operator, String whenEmpty, AtomicInteger paramCounter) {
        if (conditions.isEmpty()) return new SqlFragment(whenEmpty, Map.of());
        List<String> parts = new ArrayList<>();
        Map<String, Object> params = new HashMap<>();
        for (Condition child : conditions) {
            SqlFragment compiled = compile(child, paramCounter);
            parts.add(compiled.sql());
            params.putAll(compiled.params());
        }
        return new SqlFragment("(" + String.join(operator, parts) + ")", params);
    }

    private static String sqlOperator(Comparison comparison) {
        return switch (comparison) {
            case EQUALS -> "=";
            case NOT_EQUALS -> "!=";
            case LESS_THAN -> "<";
            case LESS_THAN_OR_EQUAL -> "<=";
            case GREATER_THAN -> ">";
            case GREATER_THAN_OR_EQUAL -> ">=";
            case LIKE_IGNORING_CASE -> "ILIKE";
        };
    }

    // Which aliases a query's rows are read through: a single item type's register_item (ri) joined to
    // its properties table (rt), or the cross-type UNION's "combined" columns.
    private enum Columns {
        SINGLE_TYPE("ri.id", "ri.item_id", "ri.item_type_id", "rt.properties", "rt.states", "ri.state", "ri."),
        COMBINED("combined.register_item_id", "combined.item_id", "combined.item_type_id", "combined.properties",
                "combined.states", "combined.visibility_state", "combined.");

        final String registerItemId;
        final String itemId;
        final String itemTypeId;
        final String properties;
        final String states;
        final String visibilityState;
        final String auditPrefix;

        Columns(String registerItemId, String itemId, String itemTypeId, String properties, String states, String visibilityState,
                  String auditPrefix) {
            this.registerItemId = registerItemId;
            this.itemId = itemId;
            this.itemTypeId = itemTypeId;
            this.properties = properties;
            this.states = states;
            this.visibilityState = visibilityState;
            this.auditPrefix = auditPrefix;
        }
    }

    private SqlFragment orderByClause(Sort sort, Columns source) {
        Map<String, Object> params = new HashMap<>();
        String expression = switch (sort.key()) {
            case SortKey.Column c -> switch (c) {
                case ITEM_ID -> source.itemId;
                case CREATED_DATE -> source.auditPrefix + COL_CREATED_DATE;
                case CREATED_BY -> source.auditPrefix + COL_CREATED_BY;
                case UPDATED_DATE -> source.auditPrefix + "updated_date";
                case UPDATED_BY -> source.auditPrefix + "updated_by";
                case VISIBILITY_STATE -> source.visibilityState;
            };
            case SortKey.ItemTypeName k -> {
                StringBuilder cases = new StringBuilder("CASE " + source.itemTypeId);
                int i = 0;
                for (var entry : k.namesByItemTypeId().entrySet()) {
                    cases.append(" WHEN :sortType_").append(i).append(" THEN :sortTypeName_").append(i);
                    params.put("sortType_" + i, entry.getKey());
                    params.put("sortTypeName_" + i, entry.getValue());
                    i++;
                }
                yield cases.append(" END").toString();
            }
            case SortKey.Property k -> cast(source.properties + "->>'" + k.propertyId() + "'", k.type());
            case SortKey.BinaryField k -> cast(k.fieldTextOfBinary().bind(
                    "(SELECT rbp.binary_id FROM register_binary_property rbp WHERE rbp.register_item_id = " + source.registerItemId
                            + " AND rbp.property_id = '" + k.propertyId() + "')"), k.type());
        };
        String direction = sort.descending() ? "DESC" : "ASC";
        return new SqlFragment("ORDER BY " + expression + " " + direction + " NULLS LAST, " + source.itemId + " ASC", params);
    }

    // ->> always yields text, so an INTEGER would sort "1", "10", "2" uncast. NULLIF(_, '') keeps an
    // empty string from failing the cast.
    private static String cast(String text, ValueType type) {
        return switch (type) {
            case TEXT -> text;
            case INTEGER -> nullIfEmpty(text) + "::bigint";
            case DECIMAL -> nullIfEmpty(text) + "::double precision";
            case DATE -> nullIfEmpty(text) + "::date";
            case DATETIME -> nullIfEmpty(text) + "::timestamptz";
            case BOOLEAN -> nullIfEmpty(text) + "::boolean";
        };
    }

    private static String nullIfEmpty(String text) {
        return "NULLIF(" + text + ", '')";
    }

    private Map<UUID, Object> propertiesById(String json) {
        Map<UUID, Object> result = new HashMap<>();
        RegisterStore.parseJson(objectMapper, json, COL_PROPERTIES).forEach((id, value) -> result.put(UUID.fromString(id), value));
        return result;
    }

    // The states document is {stateMachineId: {"currentStateId": stateId}}.
    private Map<UUID, UUID> currentStateIdsOf(String json) {
        Map<UUID, UUID> result = new HashMap<>();
        RegisterStore.parseJson(objectMapper, json, COL_STATES).forEach((stateMachineId, entry) -> {
            if (entry instanceof Map<?, ?> m && m.get(STATE_CURRENT_STATE_ID) != null) {
                result.put(UUID.fromString(stateMachineId), UUID.fromString(m.get(STATE_CURRENT_STATE_ID).toString()));
            }
        });
        return result;
    }
}

/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package org.ntrloc.graph.inventory.item;

import org.ntrloc.graph.inventory.item.ExplicitProjection.Access;
import org.ntrloc.graph.sql.JsonbProperties;
import org.ntrloc.graph.sql.SqlFragment;
import org.ntrloc.graph.inventory.item.ExplicitProjection.Condition;
import org.ntrloc.graph.inventory.item.ExplicitProjection.LinkAccess;
import org.ntrloc.graph.inventory.item.ExplicitProjection.LinkSelection;
import org.ntrloc.graph.sql.Page;
import org.ntrloc.graph.inventory.item.ExplicitProjection.Sort;
import org.ntrloc.graph.inventory.item.ExplicitProjection.SortKey;
import org.ntrloc.graph.inventory.item.ExplicitProjection.StateMachineFacet;
import org.ntrloc.graph.inventory.item.ExplicitProjection.TermsFacet;
import org.ntrloc.graph.inventory.item.ExplicitProjection.TermsFilter;
import org.ntrloc.graph.sql.ValueType;
import org.ntrloc.graph.inventory.item.CollectionProjectionResult.Audit;
import org.ntrloc.graph.inventory.item.CollectionProjectionResult.Counts;
import org.ntrloc.graph.inventory.item.CollectionProjectionResult.ItemProjectionResult;
import org.ntrloc.graph.inventory.item.CollectionProjectionResult.LinkProjectionResult;
import org.ntrloc.graph.inventory.item.CollectionProjectionResult.LinkStanding;
import org.ntrloc.graph.inventory.item.CollectionProjectionResult.ValueCount;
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
 * Projects the register: an {@link ExplicitProjection}, already resolved to ids (ItemProjectionEngine resolves it), read
 * through the register's tables into a {@link CollectionProjectionResult}.
 */
@Component
public class RegisterQueryExecutor {

    private static final String RT_PROPERTIES = "rt.properties";

    private static final String STATE_CURRENT_STATE_ID = "currentStateId";
    private static final String PARAM_ITEM_TYPE_ID = "itemTypeId";
    private static final String COL_ITEM_ID = "item_id";
    private static final String COL_PROPERTIES = "properties";
    private static final String COL_STATES = "states";
    private static final String COL_CREATED_DATE = "created_date";
    private static final String COL_CREATED_BY = "created_by";
    private static final String COL_PERSPECTIVE_ID = "perspective_id";
    private static final String COL_CATEGORY_ID = "category_id";
    private static final String COL_LINK_ID = "link_id";
    private static final String COL_REGISTER_ITEM_ID = "register_item_id";
    private static final String PARAM_HELD_ITEM_TYPE_IDS = "heldItemTypeIds";
    private static final String PARAM_CATEGORY_SANDBOX_ID = "categorySandboxId";
    private static final String AND_FALSE = "AND FALSE";
    private static final String PARAM_LIMIT = "limit";
    private static final String PARAM_COND_PREFIX = "cond_";

    private final JdbcClient jdbcClient;
    private final ObjectMapper objectMapper;

    /**
     * Creates the executor.
     *
     * @param jdbcClient runs the SQL
     * @param objectMapper reads property values
     */
    public RegisterQueryExecutor(JdbcClient jdbcClient, ObjectMapper objectMapper) {
        this.jdbcClient = jdbcClient;
        this.objectMapper = objectMapper;
    }

    /**
     * Runs a projection.
     *
     * @param projection the projection, resolved against the schema
     * @return the items found
     */
    public CollectionProjectionResult project(ExplicitProjection projection) {
        List<UUID> itemTypeIds = List.copyOf(projection.itemTypeIds());
        SqlFragment withheld = projection.withhold() ? new SqlFragment(WithheldItems.notWithheld("ri"), Map.of()) : SqlFragment.empty();
        Where where = new Where(combine(filterClause(projection.filter(), projection.linkAccess(), projection.categories()), withheld), t -> accessClause(projection.access(), t, projection.categories()));
        SqlFragment allTermsFilters = termsFiltersClause(projection.termsFilters());

        Counts counts = null;
        if (projection.count()) {
            long total = count(from(itemTypeIds, where, SqlFragment.empty()));
            long faceted = projection.termsFilters().isEmpty() ? total : count(from(itemTypeIds, where, allTermsFilters));
            counts = new Counts(total, faceted);
        }

        // Disjunctive: a facet is narrowed by every terms filter except its own property's, so a client can see the
        // other values it could switch to.
        Map<String, List<ValueCount>> termsFacetCounts = new LinkedHashMap<>();
        for (TermsFacet facet : projection.termsFacets()) {
            List<TermsFilter> others = projection.termsFilters().stream().filter(f -> !f.propertyId().equals(facet.propertyId())).toList();
            termsFacetCounts.put(facet.key(), termsFacet(from(itemTypeIds, where, termsFiltersClause(others)), facet.propertyId()));
        }
        Map<String, List<ValueCount>> stateMachineFacetCounts = new LinkedHashMap<>();
        for (StateMachineFacet facet : projection.stateMachineFacets()) {
            stateMachineFacetCounts.put(facet.key(), stateMachineFacet(from(itemTypeIds, where, SqlFragment.empty()), facet.stateMachineId()));
        }

        Map<UUID, List<Long>> linkCounts = new HashMap<>();
        List<ItemProjectionResult> items = counts != null && counts.faceted() == 0 ? List.of()
                : selectItems(from(itemTypeIds, where, allTermsFilters), projection, linkCounts);
        return new CollectionProjectionResult(withDetails(items, projection.links(), projection.linkAccess(), projection.categories()), counts, termsFacetCounts,
                stateMachineFacetCounts, linkCounts);
    }

    /**
     * Adds each item's categories and selected links: one batched query apiece per level of items, never one per item.
     */
    private List<ItemProjectionResult> withDetails(List<ItemProjectionResult> items, LinkSelection links, LinkAccess linkAccess, CategorySource categories) {
        if (items.isEmpty()) return items;
        List<UUID> ids = items.stream().map(ItemProjectionResult::registerItemId).distinct().toList();
        Map<UUID, Set<UUID>> categoryIds = categoryIds(ids, categories);
        Map<UUID, Map<UUID, List<LinkProjectionResult>>> linksBySource = links.isNone() ? Map.of() : links(ids, links, linkAccess, categories);
        return items.stream()
                .map(r -> new ItemProjectionResult(r.registerItemId(), r.itemId(), r.itemTypeId(), r.properties(), r.currentStateIds(), r.audit(),
                        categoryIds.getOrDefault(r.registerItemId(), Set.of()),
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

    private record LinkHeader(UUID sourceRegisterItemId, UUID perspectiveId, UUID registerLinkId, UUID linkId, UUID linkTypeId, Audit linkAudit,
                              UUID targetRegisterItemId, UUID targetItemId, UUID targetItemTypeId, Audit targetAudit,
                              @Nullable LinkStanding standing) {}

    private record PropertiesAndStates(Map<UUID, Object> properties, Map<UUID, UUID> currentStateIds) {}

    /**
     * The visible links from these source items through the selected perspectives, with each target's own row and,
     * through each perspective the selection nests under, the target's own links.
     */
    private Map<UUID, Map<UUID, List<LinkProjectionResult>>> links(List<UUID> sourceIds, LinkSelection selection, LinkAccess access, CategorySource categories) {
        SqlFragment visibility = linkVisibility(access, categories, "ri_mine", "rilp_mine", "ri_other");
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
        String standingJoin = selection.standings() ? "LEFT JOIN register_item_item_link_conformance rlc ON rlc.link_id = rl.link_id" : "";
        // Every row involved is COMMITTED -- the source, the link and the target -- stated for each rather than left to
        // hold through how commits repoint perspective rows.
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
                JOIN register_item_item_link_perspective rilp_mine  ON rilp_mine.register_item_id = ri_mine.id
                JOIN register_item_item_link                  rl         ON rl.id = rilp_mine.register_link_id AND rl.state = 'COMMITTED'
                JOIN register_item_item_link_perspective rilp_other ON rilp_other.register_link_id = rl.id AND rilp_other.id != rilp_mine.id
                JOIN register_item                  ri_other   ON ri_other.id = rilp_other.register_item_id AND ri_other.state = 'COMMITTED'
                %s
                WHERE ri_mine.id IN (:sourceIds)
                  AND ri_mine.state = 'COMMITTED'
                  %s
                  %s
                  %s
                """.formatted(standingColumns, standingJoin, perspectiveFilter, visibility.sql(), WithheldItems.notWithheld("ri_other")))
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
                    nestedByPerspective.getOrDefault(h.perspectiveId(), Map.of()).getOrDefault(h.targetRegisterItemId(), Map.of()));
            result.computeIfAbsent(h.sourceRegisterItemId(), k -> new LinkedHashMap<>())
                    .computeIfAbsent(h.perspectiveId(), k -> new ArrayList<>())
                    .add(new LinkProjectionResult(h.linkId(), h.registerLinkId(), h.linkTypeId(), h.perspectiveId(),
                            linkProperties.getOrDefault(h.registerLinkId(), Map.of()), h.linkAudit(), targetRow, h.standing()));
        }
        return result;
    }

    /**
     * How many visible links an item has, by the perspective they're seen through: the links links() would return for
     * it, counted rather than read. Perspectives with none are left out.
     *
     * @param itemId the item, by its business id
     * @param access which links the caller may see
     * @param categories where items' categories come from
     * @return the counts, by perspective id
     */
    public Map<UUID, Integer> countLinks(UUID itemId, LinkAccess access, CategorySource categories) {
        SqlFragment visibility = linkVisibility(access, categories, "ri_mine", "rilp_mine", "ri_other");
        Map<String, Object> params = new HashMap<>(visibility.params());
        params.put("itemId", itemId);
        Map<UUID, Integer> counts = new HashMap<>();
        jdbcClient.sql("""
                SELECT rilp_mine.perspective_id, COUNT(*) AS link_count
                FROM register_item ri_mine
                JOIN register_item_item_link_perspective rilp_mine  ON rilp_mine.register_item_id = ri_mine.id
                JOIN register_item_item_link                  rl         ON rl.id = rilp_mine.register_link_id AND rl.state = 'COMMITTED'
                JOIN register_item_item_link_perspective rilp_other ON rilp_other.register_link_id = rl.id AND rilp_other.id != rilp_mine.id
                JOIN register_item                  ri_other   ON ri_other.id = rilp_other.register_item_id AND ri_other.state = 'COMMITTED'
                WHERE ri_mine.item_id = :itemId
                  AND ri_mine.state = 'COMMITTED'
                  %s
                  %s
                GROUP BY rilp_mine.perspective_id
                """.formatted(visibility.sql(), WithheldItems.notWithheld("ri_other")))
                .params(params)
                .query((RowCallbackHandler) rs -> counts.put(rs.getObject(COL_PERSPECTIVE_ID, UUID.class), rs.getInt("link_count")));
        return counts;
    }

    @Nullable
    private static LinkStanding standing(@Nullable Integer revision, @Nullable Integer latest) {
        return revision == null || latest == null ? null : new LinkStanding(revision, latest);
    }

    /** Each target's properties and states, one query per target item type (each its own table). */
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

    /** Each link's own properties, one query per link type (each its own table). */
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

    /**
     * LinkAccess as "AND ..." clauses over a link query's aliases: source (the item's register row), followed (the
     * perspective row followed) and far (the far item's register row). An item of a type the sandbox holds is judged by the sandbox's categories.
     */
    private static SqlFragment linkVisibility(LinkAccess access, CategorySource categories, String source, String followed, String far) {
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
                String liveSource = "EXISTS (SELECT 1 FROM register_item_category source_category WHERE source_category.register_item_id = " + source + ".id"
                        + " AND (source_category.category_id, " + followed + ".perspective_id) IN (" + pairList + "))";
                if (pairs.isEmpty()) {
                    clauses.add(AND_FALSE);
                } else if (categories instanceof CategorySource.Sandbox sandbox && sandbox.holdsAny()) {
                    clauses.add("AND ((" + source + ".item_type_id NOT IN (:heldItemTypeIds) AND " + liveSource + ")"
                            + " OR (" + source + ".item_type_id IN (:heldItemTypeIds) AND EXISTS (SELECT 1 FROM sandbox_item_category source_category"
                            + " WHERE source_category.sandbox_id = :categorySandboxId AND source_category.item_id = " + source + ".item_id"
                            + " AND (source_category.category_id, " + followed + ".perspective_id) IN (" + pairList + "))))");
                    params.put(PARAM_HELD_ITEM_TYPE_IDS, sandbox.heldItemTypeIds());
                    params.put(PARAM_CATEGORY_SANDBOX_ID, sandbox.sandboxId());
                } else {
                    clauses.add("AND " + liveSource);
                }
                if (g.readableTargetItemTypeIds().isEmpty()) {
                    clauses.add(AND_FALSE);
                } else {
                    clauses.add("AND " + far + ".item_type_id IN (:readableTargetItemTypeIds)");
                    params.put("readableTargetItemTypeIds", g.readableTargetItemTypeIds());
                }
                String liveTarget = "" + far + ".id IN (SELECT register_item_id FROM register_item_category WHERE category_id IN (:targetItemReadCategoryIds))";
                if (g.targetItemReadCategoryIds().isEmpty()) {
                    clauses.add(AND_FALSE);
                } else if (categories instanceof CategorySource.Sandbox sandbox && sandbox.holdsAny()) {
                    clauses.add("AND ((" + far + ".item_type_id NOT IN (:heldItemTypeIds) AND " + liveTarget + ")"
                            + " OR (" + far + ".item_type_id IN (:heldItemTypeIds) AND " + far + ".item_id IN (SELECT item_id FROM sandbox_item_category"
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

    /** A query's filter, and its access per item type (which table a type's categories are read from). */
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

    /** The page of rows in order, each row's link counts (as the projection asks) put in linkCounts by its register row. */
    private List<ItemProjectionResult> selectItems(FromClause from, ExplicitProjection projection, Map<UUID, List<Long>> linkCounts) {
        Columns a = from.columns();
        Compiling compiling = new Compiling(projection.linkAccess(), projection.categories(), new AtomicInteger());
        List<String> countColumns = new ArrayList<>();
        Map<String, Object> countParams = new HashMap<>();
        for (int i = 0; i < projection.counts().size(); i++) {
            SqlFragment count = linkCount(projection.counts().get(i), a.registerItemId, compiling);
            countColumns.add(", " + count.sql() + " AS " + countAlias(i));
            countParams.putAll(count.params());
        }
        SqlFragment orderBy = orderByClause(projection.sort(), a);
        Page page = projection.page();
        return jdbcClient.sql("""
                SELECT %s AS register_item_id, %s AS item_id, %s AS item_type_id,
                       %s::text AS properties, %s::text AS states,
                       %screated_date AS created_date, %screated_by AS created_by,
                       %supdated_date AS updated_date, %supdated_by AS updated_by
                       %s
                FROM %s
                %s
                %s
                """.formatted(a.registerItemId, a.itemId, a.itemTypeId, a.properties, a.states,
                        a.auditPrefix, a.auditPrefix, a.auditPrefix, a.auditPrefix, String.join("", countColumns),
                        from.sql().sql(), orderBy.sql(), page == null ? "" : "LIMIT :limit OFFSET :offset"))
                .params(from.sql().params())
                .params(countParams)
                .params(orderBy.params())
                .params(page == null ? Map.of() : Map.of(PARAM_LIMIT, page.limit(), "offset", page.offset()))
                .query((rs, _) -> {
                    UUID registerItemId = rs.getObject(COL_REGISTER_ITEM_ID, UUID.class);
                    if (!countColumns.isEmpty()) {
                        List<Long> values = new ArrayList<>();
                        for (int i = 0; i < countColumns.size(); i++) values.add(rs.getLong(countAlias(i)));
                        linkCounts.put(registerItemId, values);
                    }
                    return new ItemProjectionResult(
                            registerItemId,
                            rs.getObject(COL_ITEM_ID, UUID.class),
                            rs.getObject("item_type_id", UUID.class),
                            propertiesById(rs.getString(COL_PROPERTIES)),
                            currentStateIdsOf(rs.getString(COL_STATES)),
                            new Audit(rs.getObject(COL_CREATED_DATE, OffsetDateTime.class), rs.getObject(COL_CREATED_BY, UUID.class),
                                    rs.getObject("updated_date", OffsetDateTime.class), rs.getObject("updated_by", UUID.class)),
                            Set.of(), Map.of());
                })
                .list();
    }

    /** The column a projection's count is selected as, which ORDER BY names (never a client's name). */
    private static String countAlias(int index) {
        return "agg_" + index;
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

    /** Every terms filter as "AND (...)" clauses over rt. */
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

    /**
     * The filter as an "AND ..." clause (or nothing), over the aliases ri (register_item) and rt (the item type's
     * properties table).
     */
    private SqlFragment filterClause(Condition filter, LinkAccess linkAccess, CategorySource categories) {
        if (filter == Condition.All.INSTANCE) return SqlFragment.empty();
        SqlFragment condition = compile(filter, new Subject.Item("ri", "rt"), new Compiling(linkAccess, categories, new AtomicInteger()));
        return new SqlFragment("AND " + condition.sql(), condition.params());
    }

    /**
     * Access to the type's rows as an "AND ..." clause (or nothing), over ri: by live's categories, or by the sandbox's
     * for a type it holds.
     */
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

    /**
     * Whose columns a condition reads: an item's (its register_item row, and its type's table with its properties and
     * states), or inside a Link, the link's (its type's table) and the far item's register row.
     */
    private sealed interface Subject {
        record Item(String row, String table) implements Subject {}

        record Link(String table, String farRow) implements Subject {}
    }

    /** What compiling a filter needs throughout: which links may be seen through, and a counter for unique names. */
    private record Compiling(LinkAccess linkAccess, CategorySource categories, AtomicInteger counter) {
        String next(String prefix) {
            return prefix + counter.getAndIncrement();
        }
    }

    /** A boolean SQL expression over the subject. An empty And is true and an empty Or is false, as in logic. */
    private SqlFragment compile(Condition condition, Subject subject, Compiling c) {
        return switch (condition) {
            case Condition.All _ -> new SqlFragment("TRUE", Map.of());
            case Condition.ItemIdIs i -> {
                String param = c.next(PARAM_COND_PREFIX);
                yield new SqlFragment(item(subject, i).row() + ".item_id = :" + param, Map.of(param, i.itemId()));
            }
            case Condition.And a -> join(a.conditions(), " AND ", "TRUE", subject, c);
            case Condition.Or o -> join(o.conditions(), " OR ", "FALSE", subject, c);
            case Condition.Not n -> {
                SqlFragment child = compile(n.condition(), subject, c);
                yield new SqlFragment("NOT (" + child.sql() + ")", child.params());
            }
            case Condition.PropertyExists e -> JsonbProperties.exists(properties(subject), e.propertyId());
            case Condition.PropertyCompare p when p.mayHoldList() -> JsonbProperties.compareMaybeList(properties(subject), p.propertyId(),
                    p.comparison(), c.next(PARAM_COND_PREFIX), p.value(), p.type());
            case Condition.PropertyCompare p -> JsonbProperties.compare(properties(subject), p.propertyId(), p.comparison(),
                    c.next(PARAM_COND_PREFIX), p.value(), p.type());
            case Condition.InState i -> new SqlFragment(
                    "(" + item(subject, i).table() + ".states::jsonb)->'" + i.stateMachineId() + "'->>'" + STATE_CURRENT_STATE_ID + "' = '"
                            + i.stateId() + "'", Map.of());
            case Condition.Link l -> link(l, item(subject, l), c);
            case Condition.LinkedItem l -> linkedItem(l, subject, c);
        };
    }

    private static Subject.Item item(Subject subject, Condition condition) {
        if (subject instanceof Subject.Item item) return item;
        throw new IllegalArgumentException(condition.getClass().getSimpleName() + " tests an item, not a link");
    }

    private static String properties(Subject subject) {
        return switch (subject) {
            case Subject.Item i -> i.table() + ".properties";
            case Subject.Link l -> l.table() + ".properties";
        };
    }

    /** A Link's rows: the tables to read them from, and what they must pass (over source, the item's register row). */
    private record LinkRows(String tables, String where, Map<String, Object> params) {}

    /**
     * An item's visible links through a Link's perspective that pass its condition: as links() reads them (every row
     * committed, the link visible, its far item not withheld), with the link's own properties for the condition, whose
     * subject is the link.
     */
    private LinkRows linkRows(Condition.Link link, String source, Compiling c) {
        String n = c.next("");
        String followed = "link_mine_" + n;
        String row = "link_" + n;
        String other = "link_other_" + n;
        String far = "link_far_" + n;
        String table = "link_properties_" + n;
        String perspective = "linkPerspective_" + n;
        SqlFragment visibility = linkVisibility(c.linkAccess(), c.categories(), source, followed, far);
        SqlFragment test = compile(link.condition(), new Subject.Link(table, far), c);
        Map<String, Object> params = new HashMap<>(visibility.params());
        params.putAll(test.params());
        params.put(perspective, link.perspectiveId());
        String tables = """
                register_item_item_link_perspective %1$s
                    JOIN register_item_item_link %2$s ON %2$s.id = %1$s.register_link_id AND %2$s.state = 'COMMITTED'
                    JOIN register_item_item_link_perspective %3$s ON %3$s.register_link_id = %2$s.id AND %3$s.id != %1$s.id
                    JOIN register_item %4$s ON %4$s.id = %3$s.register_item_id AND %4$s.state = 'COMMITTED'
                    LEFT JOIN %5$s %6$s ON %6$s.register_link_id = %2$s.id""".formatted(followed, row, other, far,
                RegisterStore.linkTableNameFor(link.linkTypeId()), table);
        String where = "%1$s.register_item_id = %2$s.id AND %1$s.perspective_id = :%3$s %4$s %5$s AND (%6$s)".formatted(followed, source,
                perspective, visibility.sql(), WithheldItems.notWithheld(far), test.sql());
        return new LinkRows(tables, where, params);
    }

    /** The item has such a link. */
    private SqlFragment link(Condition.Link link, Subject.Item from, Compiling c) {
        LinkRows rows = linkRows(link, from.row(), c);
        return new SqlFragment("EXISTS (SELECT 1 FROM " + rows.tables() + " WHERE " + rows.where() + ")", rows.params());
    }

    /** How many such links the row (by its register row's id) has, as a correlated count. */
    private SqlFragment linkCount(Condition.Link link, String registerItemId, Compiling c) {
        String source = c.next("count_source_");
        LinkRows rows = linkRows(link, source, c);
        return new SqlFragment("(SELECT COUNT(*) FROM register_item " + source + ", " + rows.tables() + " WHERE " + source + ".id = " + registerItemId
                + " AND " + rows.where() + ")", rows.params());
    }

    /** The far item passes its type's condition: one EXISTS over its type's table per type, any of them. */
    private SqlFragment linkedItem(Condition.LinkedItem linked, Subject subject, Compiling c) {
        if (!(subject instanceof Subject.Link link)) throw new IllegalArgumentException("LinkedItem tests a link's far end, inside a Link");
        List<SqlFragment> branches = new ArrayList<>();
        linked.byItemType().forEach((itemTypeId, condition) -> {
            String table = c.next("linked_item_");
            String type = c.next("linkedItemType_");
            SqlFragment test = compile(condition, new Subject.Item(link.farRow(), table), c);
            Map<String, Object> params = new HashMap<>(test.params());
            params.put(type, itemTypeId);
            branches.add(new SqlFragment("(%1$s.item_type_id = :%2$s AND EXISTS (SELECT 1 FROM %3$s %4$s WHERE %4$s.register_item_id = %1$s.id AND (%5$s)))"
                    .formatted(link.farRow(), type, RegisterStore.tableNameFor(itemTypeId), table, test.sql()), params));
        });
        return JsonbProperties.join(branches, " OR ", "FALSE");
    }

    private SqlFragment join(List<Condition> conditions, String operator, String whenEmpty, Subject subject, Compiling c) {
        List<SqlFragment> parts = new ArrayList<>();
        for (Condition child : conditions) parts.add(compile(child, subject, c));
        return JsonbProperties.join(parts, operator, whenEmpty);
    }

    /**
     * Which aliases a query's rows are read through: a single item type's register_item (ri) joined to its properties
     * table (rt), or the cross-type UNION's "combined" columns.
     */
    private enum Columns {
        SINGLE_TYPE("ri.id", "ri.item_id", "ri.item_type_id", RT_PROPERTIES, "rt.states", "ri.state", "ri."),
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
        List<String> keys = new ArrayList<>();
        for (Sort.Order order : sort.orders()) {
            String expression = switch (order.key()) {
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
                    int i = params.size();
                    for (var entry : k.namesByItemTypeId().entrySet()) {
                        cases.append(" WHEN :sortType_").append(i).append(" THEN :sortTypeName_").append(i);
                        params.put("sortType_" + i, entry.getKey());
                        params.put("sortTypeName_" + i, entry.getValue());
                        i++;
                    }
                    yield cases.append(" END").toString();
                }
                case SortKey.Property k -> JsonbProperties.cast(source.properties + "->>'" + k.propertyId() + "'", k.type());
                case SortKey.Count k -> countAlias(k.index());
            };
            keys.add(expression + (order.descending() ? " DESC" : " ASC") + " NULLS LAST");
        }
        return new SqlFragment("ORDER BY " + String.join(", ", keys) + ", " + source.itemId + " ASC", params);
    }

    private Map<UUID, Object> propertiesById(String json) {
        Map<UUID, Object> result = new HashMap<>();
        RegisterStore.parseJson(objectMapper, json, COL_PROPERTIES).forEach((id, value) -> result.put(UUID.fromString(id), value));
        return result;
    }

    /** The states document is {stateMachineId: {"currentStateId": stateId}}. */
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

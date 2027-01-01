/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package org.ntrloc.graph.inventory.item.projection;

import org.ntrloc.graph.inventory.item.projection.lang.ItemBinaryLinkProjectionSpec;
import org.ntrloc.graph.inventory.item.projection.lang.ProjectedItem;
import org.ntrloc.graph.inventory.item.projection.lang.ProjectedItemBinaryLink;
import org.ntrloc.graph.configuration.access.grant.UserGrantsView;
import org.ntrloc.graph.inventory.binary.BinaryReadService;
import org.ntrloc.graph.inventory.binary.projection.ProjectedBinary;
import org.ntrloc.graph.sql.Comparison;
import org.ntrloc.graph.sql.ValueType;
import org.ntrloc.graph.inventory.item.BinaryLinkQuery;
import org.ntrloc.graph.inventory.item.BinaryLinkRegisterReader;
import org.ntrloc.graph.inventory.item.BinaryLinkRegisterRecord;
import org.ntrloc.graph.inventory.item.CategorySource;
import org.ntrloc.graph.inventory.item.RegisterStoreReader;
import org.ntrloc.graph.configuration.schema.type.SchemaService;
import org.ntrloc.graph.configuration.schema.PropertyType;
import org.ntrloc.graph.configuration.schema.view.admin.AdminBinaryLinkPerspectiveView;
import org.ntrloc.graph.configuration.schema.view.admin.AdminBinaryLinkView;
import org.ntrloc.graph.configuration.schema.view.admin.AdminItemDefinitionView;
import org.ntrloc.graph.configuration.schema.view.admin.AdminPropertyDefinitionView;
import org.ntrloc.graph.configuration.schema.view.admin.AdminSchemaView;
import org.ntrloc.graph.inventory.lang.AndPredicate;
import org.ntrloc.graph.inventory.lang.LinkPredicate;
import org.ntrloc.graph.inventory.lang.LinkedItemPredicate;
import org.ntrloc.graph.inventory.lang.NotPredicate;
import org.ntrloc.graph.inventory.lang.OrPredicate;
import org.ntrloc.graph.inventory.lang.Predicate;
import org.ntrloc.graph.inventory.lang.PropertyExistencePredicate;
import org.ntrloc.graph.inventory.lang.PropertyValuePredicate;
import org.ntrloc.graph.inventory.lang.StateValuePredicate;
import org.springframework.http.HttpStatus;
import org.springframework.lang.Nullable;
import org.springframework.stereotype.Component;
import org.springframework.web.server.ResponseStatusException;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.TreeMap;
import java.util.function.Supplier;
import java.util.stream.Collectors;

/**
 * The binaries items hold, added to projected items: Entity Read works out which binary links the caller may read on
 * each item, the register follows them for the whole page at once, and Binary Read projects only the binaries reached,
 * as it's asked to.
 */
@Component
public class ItemBinaries {

    private static final String CREATED_DATE = "createdDate";

    private final SchemaService schemaService;
    private final RegisterStoreReader registerStore;
    private final BinaryLinkRegisterReader binaryLinks;
    private final BinaryReadService binaryRead;
    private final ProjectedUserInfoEnricher userInfo;

    /**
     * Creates the service.
     *
     * @param schemaService reads binary links
     * @param registerStore reads items
     * @param binaryLinks reads item–binary links
     * @param binaryRead reads binaries
     * @param userInfo names uploaders
     */
    public ItemBinaries(SchemaService schemaService, RegisterStoreReader registerStore, BinaryLinkRegisterReader binaryLinks,
                        BinaryReadService binaryRead, ProjectedUserInfoEnricher userInfo) {
        this.schemaService = schemaService;
        this.registerStore = registerStore;
        this.binaryLinks = binaryLinks;
        this.binaryRead = binaryRead;
        this.userInfo = userInfo;
    }

    /** One binary link of the items' types, with what's asked of it. */
    private record Level(String name, AdminBinaryLinkPerspectiveView perspective, AdminBinaryLinkView linkType,
                         ItemBinaryLinkProjectionSpec spec) {}

    /**
     * The items, each with the binaries it holds through the binary links asked for (null: every one, one hop), as far as
     * the caller may read them. queriedTypeIds: the item types the projection spans, which a named binary link must be on.
     * Proxies are left as they are.
     *
     * @param items the items
     * @param requested the binary links asked for; null for every one, one hop
     * @param queriedTypeIds the item types the projection spans
     * @param grants the caller's grants
     * @param categories where items' categories come from
     * @param binaryBaseUrl the base of binary addresses
     * @return the items, with their binaries
     */
    public List<ProjectedItem> add(List<ProjectedItem> items, @Nullable Map<String, ItemBinaryLinkProjectionSpec> requested,
                                   Set<UUID> queriedTypeIds, UserGrantsView grants, CategorySource categories, String binaryBaseUrl) {
        AdminSchemaView schema = schemaService.getAdminSchema();
        Map<String, AdminItemDefinitionView> typesByName = schema.items().stream()
                .collect(Collectors.toMap(AdminItemDefinitionView::name, t -> t, (a, _) -> a));
        checkNamed(requested, schema, queriedTypeIds);
        List<ProjectedItem> own = items.stream().filter(i -> i.proxy() == null && typesByName.containsKey(i.itemType())).toList();
        if (own.isEmpty()) return items;

        List<Level> levels = levels(own, typesByName, requested, schema);
        if (levels.isEmpty()) return items.stream().map(i -> own.contains(i) ? i.withBinaries(Map.of()) : i).toList();
        Map<UUID, Set<UUID>> categoriesByItem = grants.isAdmin() ? Map.of() : categoriesOf(own, categories);
        Map<UUID, Map<String, List<ProjectedItemBinaryLink>>> held = new HashMap<>();
        for (Level level : levels) {
            List<ProjectedItem> holders = own.stream()
                    .filter(i -> holdsThrough(typesByName.get(i.itemType()), level))
                    .filter(i -> grants.mayReadBinaryLink(() -> categoriesByItem.getOrDefault(i.itemId(), Set.of()), level.perspective().id()))
                    .toList();
            if (holders.isEmpty()) continue;
            holders.forEach(i -> held.computeIfAbsent(i.itemId(), k -> new LinkedHashMap<>()).put(level.name(), new ArrayList<>()));
            follow(level, holders, grants, categoriesByItem, binaryBaseUrl).forEach((itemId, links) ->
                    held.get(itemId).get(level.name()).addAll(links));
        }
        return items.stream().map(i -> own.contains(i) ? i.withBinaries(held.getOrDefault(i.itemId(), Map.of())) : i).toList();
    }

    /**
     * How many binaries a (local) item holds, by binary link name: through the binary links the caller may read, as add
     * would return them; a binary link with none is left out.
     *
     * @param itemId the item
     * @param itemTypeId its type
     * @param grants the caller's grants
     * @param categories where items' categories come from
     * @return the counts, by binary link name
     */
    public Map<String, Integer> counts(UUID itemId, UUID itemTypeId, UserGrantsView grants, CategorySource categories) {
        AdminItemDefinitionView type = schemaService.getAdminSchema().items().stream()
                .filter(t -> t.id().equals(itemTypeId)).findFirst().orElse(null);
        Map<String, Integer> counts = new TreeMap<>();
        if (type == null) return counts;
        Map<UUID, Set<UUID>> read = new HashMap<>(1);
        Supplier<Set<UUID>> itemCategories = () -> read.computeIfAbsent(itemId, id -> registerStore.getCategoryIdsForItem(id, categories));
        type.binaryLinks().forEach((name, perspective) -> {
            if (!grants.mayReadBinaryLink(itemCategories, perspective.id())) return;
            int count = binaryLinks.counts(List.of(itemId), perspective.id()).getOrDefault(itemId, 0);
            if (count > 0) counts.put(name, count);
        });
        return counts;
    }

    private static boolean holdsThrough(AdminItemDefinitionView type, Level level) {
        AdminBinaryLinkPerspectiveView perspective = type.binaryLinks().get(level.name());
        return perspective != null && perspective.id().equals(level.perspective().id());
    }

    /**
     * The links each holder has through the level's binary link, with the properties the caller may read, and their
     * binaries.
     */
    private Map<UUID, List<ProjectedItemBinaryLink>> follow(Level level, List<ProjectedItem> holders, UserGrantsView grants,
                                                           Map<UUID, Set<UUID>> categoriesByItem, String binaryBaseUrl) {
        Map<UUID, AdminPropertyDefinitionView> properties = AdminSchemaView.properties(level.linkType());
        Map<String, AdminPropertyDefinitionView> byName = properties.values().stream()
                .collect(Collectors.toMap(AdminPropertyDefinitionView::name, p -> p, (a, _) -> a));
        ItemBinaryLinkProjectionSpec spec = level.spec();
        if (spec.limit() != null && spec.limit() < 0) throw badRequest("A binary link limit can't be negative");
        BinaryLinkQuery query = new BinaryLinkQuery(holders.stream().map(ProjectedItem::itemId).toList(), level.perspective().id(),
                level.linkType().id(), condition(spec.filter(), byName, level.name(), grants), sort(spec, byName, level.name(), grants),
                spec.limit());
        List<BinaryLinkRegisterRecord> found = binaryLinks.follow(query);
        Map<UUID, ProjectedBinary> binaries = userInfo.enrichBinaries(binaryRead.each(
                found.stream().map(BinaryLinkRegisterRecord::binaryId).collect(Collectors.toSet()), spec.properties(), spec.links()));
        Map<UUID, List<ProjectedItemBinaryLink>> byItem = new LinkedHashMap<>();
        for (BinaryLinkRegisterRecord link : found) {
            ProjectedBinary binary = binaries.get(link.binaryId());
            if (binary == null) continue;
            Map<String, Object> readable = new LinkedHashMap<>();
            link.properties().forEach((propertyId, value) -> {
                AdminPropertyDefinitionView property = properties.get(propertyId);
                if (property != null && grants.mayReadBinaryLinkProperty(() -> categoriesByItem.getOrDefault(link.itemId(), Set.of()), propertyId)) {
                    readable.put(property.name(), value);
                }
            });
            byItem.computeIfAbsent(link.itemId(), k -> new ArrayList<>())
                    .add(new ProjectedItemBinaryLink(binary.withUrls(BinaryContentPaths.through(binaryBaseUrl, link.itemId(), link.linkId(),
                            link.binaryId())), new ProjectedItemBinaryLink.Link(link.linkId(), readable)));
        }
        return byItem;
    }

    /**
     * Each binary link asked for, on each of the items' types that has it (a trait's is one perspective on every type).
     */
    private static List<Level> levels(List<ProjectedItem> items, Map<String, AdminItemDefinitionView> typesByName,
                                      @Nullable Map<String, ItemBinaryLinkProjectionSpec> requested, AdminSchemaView schema) {
        Map<UUID, AdminBinaryLinkView> linkTypes = schema.binaryLinks().stream().collect(Collectors.toMap(AdminBinaryLinkView::id, l -> l));
        Map<UUID, Level> levels = new LinkedHashMap<>();
        items.stream().map(ProjectedItem::itemType).distinct().map(typesByName::get).forEach(type ->
                type.binaryLinks().forEach((name, perspective) -> {
                    if (requested != null && !requested.containsKey(name)) return;
                    ItemBinaryLinkProjectionSpec spec = requested == null || requested.get(name) == null
                            ? ItemBinaryLinkProjectionSpec.ALL : requested.get(name);
                    AdminBinaryLinkView linkType = linkTypes.get(perspective.linkId());
                    if (linkType != null) levels.putIfAbsent(perspective.id(), new Level(name, perspective, linkType, spec));
                }));
        return List.copyOf(levels.values());
    }

    private static void checkNamed(@Nullable Map<String, ItemBinaryLinkProjectionSpec> requested, AdminSchemaView schema, Set<UUID> queriedTypeIds) {
        if (requested == null) return;
        Set<String> available = schema.items().stream().filter(t -> queriedTypeIds.contains(t.id()))
                .flatMap(t -> t.binaryLinks().keySet().stream()).collect(Collectors.toSet());
        requested.keySet().stream().filter(name -> !available.contains(name)).findFirst()
                .ifPresent(name -> { throw badRequest("No binary link '" + name + "' here"); });
    }

    private Map<UUID, Set<UUID>> categoriesOf(List<ProjectedItem> items, CategorySource categories) {
        Set<UUID> ids = items.stream().map(ProjectedItem::itemId).collect(Collectors.toSet());
        if (categories == CategorySource.Live.INSTANCE) return registerStore.getCategoryIdsForItems(ids);
        Map<UUID, Set<UUID>> byItem = new HashMap<>();
        ids.forEach(id -> byItem.put(id, registerStore.getCategoryIdsForItem(id, categories)));
        return byItem;
    }

    /**
     * A filter on the link's properties. A non-admin filters only by properties some grant of theirs lets them read.
     */
    private static BinaryLinkQuery.Condition condition(@Nullable Predicate predicate, Map<String, AdminPropertyDefinitionView> properties,
                                                       String owner, UserGrantsView grants) {
        if (predicate == null) return BinaryLinkQuery.Condition.All.INSTANCE;
        return switch (predicate) {
            case AndPredicate and -> new BinaryLinkQuery.Condition.And(and.predicates().stream().map(p -> condition(p, properties, owner, grants)).toList());
            case OrPredicate or -> new BinaryLinkQuery.Condition.Or(or.predicates().stream().map(p -> condition(p, properties, owner, grants)).toList());
            case NotPredicate not -> new BinaryLinkQuery.Condition.Not(condition(not.predicate(), properties, owner, grants));
            case PropertyExistencePredicate p -> new BinaryLinkQuery.Condition.PropertyExists(property(properties, p.propertyName(), owner, grants).id());
            case PropertyValuePredicate p -> {
                AdminPropertyDefinitionView property = property(properties, p.propertyName(), owner, grants);
                Comparison comparison = p.operator().comparison();
                ValueType type = comparison == Comparison.LIKE_IGNORING_CASE ? ValueType.TEXT : valueType(property.type());
                if (p.value() == null || !type.accepts(p.value())) {
                    throw badRequest("'" + p.value() + "' isn't a value of type " + property.type() + ", as '" + p.propertyName() + "' needs");
                }
                yield new BinaryLinkQuery.Condition.PropertyCompare(property.id(), comparison, p.value(), type);
            }
            case StateValuePredicate _ -> throw badRequest("Binary links have no states");
            case LinkPredicate _, LinkedItemPredicate _ -> throw badRequest("A binary link's filter can't test links");
        };
    }

    private static BinaryLinkQuery.Sort sort(ItemBinaryLinkProjectionSpec spec, Map<String, AdminPropertyDefinitionView> properties, String owner,
                                             UserGrantsView grants) {
        boolean descending = "DESC".equalsIgnoreCase(spec.sortDirection());
        if (spec.sortField() == null || spec.sortField().equals(CREATED_DATE)) return new BinaryLinkQuery.Sort(null, ValueType.TEXT, descending);
        AdminPropertyDefinitionView property = property(properties, spec.sortField(), owner, grants);
        return new BinaryLinkQuery.Sort(property.id(), valueType(property.type()), descending);
    }

    private static AdminPropertyDefinitionView property(Map<String, AdminPropertyDefinitionView> properties, String name, String owner,
                                                        UserGrantsView grants) {
        AdminPropertyDefinitionView property = properties.get(name);
        boolean readable = property != null && (grants.isAdmin()
                || grants.binaryLinks().propertyReadByCategory().values().stream().anyMatch(ids -> ids.contains(property.id())));
        if (!readable) throw badRequest("Binary link '" + owner + "' has no property '" + name + "'");
        return property;
    }

    private static ValueType valueType(PropertyType type) {
        return switch (type) {
            case STRING -> ValueType.TEXT;
            case INTEGER -> ValueType.INTEGER;
            case DECIMAL -> ValueType.DECIMAL;
            case DATE -> ValueType.DATE;
            case DATETIME -> ValueType.DATETIME;
            case BOOLEAN -> ValueType.BOOLEAN;
        };
    }

    private static ResponseStatusException badRequest(String message) {
        return new ResponseStatusException(HttpStatus.BAD_REQUEST, message);
    }
}

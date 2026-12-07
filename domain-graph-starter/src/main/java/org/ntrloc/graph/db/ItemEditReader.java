package org.ntrloc.graph.db;

import org.ntrloc.graph.db.partition.authorization.repository.UserGrantsView;
import org.ntrloc.graph.db.partition.register.ConformanceRegister;
import org.ntrloc.graph.db.partition.register.ConformanceRegister.CardinalityStanding;
import org.ntrloc.graph.db.partition.register.RegisterStoreReader;
import org.ntrloc.graph.db.partition.schema.AllowedValue;
import org.ntrloc.graph.db.partition.schema.CardinalityRevisions;
import org.ntrloc.graph.db.partition.schema.ControlledListService;
import org.ntrloc.graph.db.partition.schema.SchemaService;
import org.ntrloc.graph.db.partition.schema.StructuralDefinitions;
import org.ntrloc.graph.db.partition.schema.StructuralDefinitions.Problem;
import org.ntrloc.graph.db.partition.schema.StructuralRevisions;
import org.ntrloc.graph.db.partition.schema.definition.PropertyType;
import org.ntrloc.graph.db.partition.schema.definition.PropertyUsage;
import org.ntrloc.graph.db.partition.schema.definition.view.admin.AdminItemDefinitionView;
import org.ntrloc.graph.db.partition.schema.definition.view.admin.AdminItemLinkPerspectiveView;
import org.ntrloc.graph.db.partition.schema.definition.view.admin.AdminLinkView;
import org.ntrloc.graph.db.partition.schema.definition.view.admin.AdminPropertyDefinitionView;
import org.ntrloc.graph.db.partition.schema.definition.view.admin.AdminPropertyGroupView;
import org.ntrloc.graph.db.partition.schema.definition.view.admin.AdminSchemaView;
import org.ntrloc.graph.db.partition.schema.repository.CardinalityRevisionStore.Revision;
import org.ntrloc.graph.db.partition.schema.repository.StructuralRevisionStore.Latest;
import org.ntrloc.graph.projection.ItemEdit;
import org.ntrloc.graph.projection.ItemEdit.ToMeet;
import org.ntrloc.graph.projection.ProjectedConformance;
import org.ntrloc.graph.projection.ProjectedConformance.PerspectiveStanding;
import org.ntrloc.graph.projection.ProjectedItem;
import org.ntrloc.graph.projection.ProjectedItemPermissions;
import org.ntrloc.graph.projection.ProjectedLink;
import org.springframework.lang.Nullable;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.function.Supplier;
import java.util.stream.Collectors;

/**
 * What a single-item read says about where the item stands and what may be edited on it (docs/ntrloc-schema-evolution-plan.md
 * steps 2.5, 4.6, 5.6, 5.7; decisions 11, 18, 22, 23, 36-40): the item's and its links' revisions, their properties as
 * their own revisions define them with what this reader may change, the link limits at the item's own cardinality
 * revisions, and per axis one group per newer revision with only what's lacking for it. Made from the item as projected
 * with its permissions, which it replaces. Everything named is what `grants` may see: properties it may read on an item
 * with these categories, link properties it may read from it, perspectives onto item types it may read.
 */
@Component
class ItemEditReader {

    private static final String SCALARS = "scalars";
    private static final String GROUPS = "groups";

    private final ConformanceRegister conformance;
    private final RegisterStoreReader register;
    private final StructuralRevisions revisions;
    private final CardinalityRevisions cardinalityRevisions;
    private final SchemaService schemaService;
    private final ControlledListService controlledLists;

    ItemEditReader(ConformanceRegister conformance, RegisterStoreReader register, StructuralRevisions revisions,
                   CardinalityRevisions cardinalityRevisions, SchemaService schemaService, ControlledListService controlledLists) {
        this.conformance = conformance;
        this.register = register;
        this.revisions = revisions;
        this.cardinalityRevisions = cardinalityRevisions;
        this.schemaService = schemaService;
        this.controlledLists = controlledLists;
    }

    /** The item as a single-item read returns it. `item` was projected with its permissions. */
    ProjectedItem annotate(ProjectedItem item, UserGrantsView grants, Supplier<Set<UUID>> categoryIds) {
        AdminSchemaView schema = schemaService.getAdminSchema();
        AdminItemDefinitionView type = schema.items().stream().filter(t -> t.name().equals(item.itemType())).findFirst().orElse(null);
        if (type == null) return item.withoutPermissions();
        Set<UUID> readable = grants.isAdmin() ? null : readable(grants.propertyReadGrantsByCategory(), categoryIds.get());
        Set<UUID> readableLinkProperties = grants.isAdmin() ? null : readable(grants.linkPropertyReadGrantsByCategory(), categoryIds.get());
        Map<UUID, List<AllowedValue>> lists = new HashMap<>();
        Map<String, List<ProjectedLink>> links = annotateLinks(schema, type, item.links(), readableLinkProperties, lists);

        var standing = conformance.standing(item.itemId()).orElse(null);
        List<Latest> structure = standing == null ? revisions.from(type.id(), 1) : revisions.from(type.id(), standing.revision());
        if (structure.isEmpty()) return item.withoutPermissions();
        int own = structure.getFirst().revision();
        int latest = structure.getLast().revision();
        ProjectedItemPermissions permissions = item.permissions();
        Defined definitions = definitions(structure);
        Map<String, Object> editTree = permissions == null ? null : permissions.edit();
        Map<UUID, String> pathOf = new HashMap<>();
        paths(type.properties(), type.groups(), "", pathOf);
        List<ToMeet> toMeet = new ArrayList<>();
        if (structure.size() > 1) {
            Map<UUID, Object> values = register.committedValues(type.id(), List.of(item.itemId())).getOrDefault(item.itemId(), Map.of());
            structure.subList(1, structure.size()).forEach(r -> toMeet.add(ToMeet.structure(ItemEdit.Axis.STRUCTURE, r.revision(),
                    gaps(r, values, names(structure.getLast()), readable), defines(r, definitions, pathOf, readable, editTree, lists))));
        }
        Map<UUID, Integer> cardinality = standing == null ? Map.of() : standing.cardinality();
        Map<UUID, CardinalityStanding> behind = standing == null ? Map.of() : standing.cardinalityBehind();
        Map<UUID, AdminItemLinkPerspectiveView> all = schema.allPerspectives();
        List<String> creatable = permissions == null || permissions.createLinks() == null ? List.of() : permissions.createLinks();
        Map<String, ItemEdit.Link> editLinks = new LinkedHashMap<>();
        List<PerspectiveStanding> standings = new ArrayList<>();
        if (type.links() != null) {
            Map<UUID, List<Revision>> limitsOf = cardinalityRevisions.all(type.links().values().stream().flatMap(List::stream)
                    .map(AdminItemLinkPerspectiveView::id).collect(Collectors.toSet()));
            type.links().forEach((name, ends) -> ends.forEach(p -> {
                if (editLinks.containsKey(name) || !maySee(schema, all, p, grants)) return;
                int ownRevision = Math.max(1, cardinality.getOrDefault(p.id(), 0));
                List<Revision> limits = limitsOf.getOrDefault(p.id(), List.of()).stream().filter(r -> r.revision() >= ownRevision).toList();
                if (limits.isEmpty()) return;
                Revision ownLimits = cardinality.containsKey(p.id()) ? limits.getFirst() : limits.getLast();
                editLinks.put(name, new ItemEdit.Link(ownLimits.revision(), ownLimits.min(), ownLimits.max(), creatable.contains(name)));
                CardinalityStanding perspectiveStanding = behind.get(p.id());
                if (perspectiveStanding == null) return;
                standings.add(new PerspectiveStanding(name, perspectiveStanding.revision(), perspectiveStanding.latest()));
                int count = register.countLinksForPerspective(item.itemId(), p.id());
                limits.stream().filter(r -> r.revision() > perspectiveStanding.revision()).forEach(r -> toMeet.add(ToMeet.linkCount(name,
                        r.revision(), new ProjectedConformance.Limits(r.min(), r.max()), unmet(r, count))));
            }));
        }
        Contents contents = contents(type.properties(), type.groups(), definitions, readable, editTree, item.properties(), lists);
        ItemEdit edit = new ItemEdit(own, contents.properties(), contents.groups(), editLinks, permissions != null && permissions.delete(), toMeet);
        ProjectedConformance summary = new ProjectedConformance(own, latest, standings);
        return item.forEditing(links, summary, edit);
    }

    // Each link with its own revision and edit: its link properties at its revision, whether it may be removed, and per
    // newer revision of its link type what it lacks (judged from the standing and values read with it).
    private Map<String, List<ProjectedLink>> annotateLinks(AdminSchemaView schema, AdminItemDefinitionView type,
                                                           Map<String, List<ProjectedLink>> links, @Nullable Set<UUID> readable,
                                                           Map<UUID, List<AllowedValue>> lists) {
        Map<String, List<ProjectedLink>> annotated = new LinkedHashMap<>();
        // Each link type's revisions, read once for all its links.
        Map<UUID, List<Latest>> revisionsOf = new HashMap<>();
        links.forEach((name, list) -> {
            List<AdminItemLinkPerspectiveView> ends = type.links() == null ? List.of() : type.links().getOrDefault(name, List.of());
            AdminLinkView linkType = ends.isEmpty() ? null
                    : schema.links().stream().filter(l -> l.id().equals(ends.getFirst().linkId())).findFirst().orElse(null);
            annotated.put(name, list.stream().map(link -> linkType == null ? link.forEditing(null, null)
                    : annotate(link, linkType, revisionsOf.computeIfAbsent(linkType.id(), id -> revisions.from(id, 1)), readable, lists)).toList());
        });
        return annotated;
    }

    // `all`: the link type's revisions, oldest first.
    private ProjectedLink annotate(ProjectedLink link, AdminLinkView linkType, List<Latest> all, @Nullable Set<UUID> readable,
                                   Map<UUID, List<AllowedValue>> lists) {
        if (all.isEmpty()) return link.forEditing(null, null);
        ProjectedLink.Behind behind = link.behind();
        int own = behind == null ? all.getLast().revision() : behind.revision();
        List<Latest> structure = all.stream().filter(r -> r.revision() >= own).toList();
        if (structure.isEmpty()) return link.forEditing(null, null);
        ProjectedItemPermissions permissions = link.permissions();
        Map<String, Object> editTree = permissions == null ? null : permissions.edit();
        Defined definitions = definitions(structure);
        Map<UUID, String> pathOf = new HashMap<>();
        paths(linkType.properties(), linkType.groups(), "", pathOf);
        List<ToMeet> toMeet = behind == null ? List.of() : structure.subList(1, structure.size()).stream()
                .map(r -> ToMeet.structure(ItemEdit.Axis.LINK_TYPE, r.revision(), gaps(r, behind.values(), names(structure.getLast()), readable),
                        defines(r, definitions, pathOf, readable, editTree, lists)))
                .toList();
        Contents contents = contents(linkType.properties(), linkType.groups(), definitions, readable, editTree, link.properties(), lists);
        ItemEdit.LinkEdit edit = new ItemEdit.LinkEdit(structure.getFirst().revision(), contents.properties(), contents.groups(),
                permissions != null && permissions.delete(), toMeet);
        return link.forEditing(behind == null ? null : new ProjectedConformance(behind.revision(), behind.latest()), edit);
    }

    // Each readable property whose definition at `r` differs from the edit's, as `r` defines it, by dot path.
    private List<ItemEdit.Property> defines(Latest r, Defined base, Map<UUID, String> pathOf, @Nullable Set<UUID> readable,
                                            @Nullable Map<String, Object> editTree, Map<UUID, List<AllowedValue>> lists) {
        List<ItemEdit.Property> defines = new ArrayList<>();
        for (StructuralDefinitions.Property p : r.definitions().properties()) {
            String path = pathOf.get(p.id());
            StructuralDefinitions.Property was = base.definitions().get(p.id());
            if (path == null || was == null || (readable != null && !readable.contains(p.id())) || sameRule(was, p)) continue;
            defines.add(new ItemEdit.Property(path, p.type(), p.cardinality(), p.usage(), r.revision(),
                    p.controlledListId() == null ? null : listValues(lists, p.controlledListId(), p.type()),
                    p.usage() != PropertyUsage.DEPRECATED && writableAt(editTree, path)));
        }
        return defines;
    }

    // A controlled list's values, read once per read (`lists`).
    private List<AllowedValue> listValues(Map<UUID, List<AllowedValue>> lists, UUID listId, PropertyType type) {
        return lists.computeIfAbsent(listId, id -> controlledLists.getValues(id, type));
    }

    private static boolean sameRule(StructuralDefinitions.Property a, StructuralDefinitions.Property b) {
        return a.type() == b.type() && a.cardinality() == b.cardinality() && a.usage() == b.usage()
                && java.util.Objects.equals(a.controlledListId(), b.controlledListId());
    }

    // Every property's dot path within its owner's groups, by id.
    private static void paths(List<AdminPropertyDefinitionView> properties, List<AdminPropertyGroupView> groups, String prefix,
                              Map<UUID, String> pathOf) {
        properties.forEach(p -> pathOf.put(p.id(), prefix + p.name()));
        groups.forEach(g -> paths(g.properties(), g.groups(), prefix + g.name() + ".", pathOf));
    }

    private static boolean writableAt(@Nullable Map<String, Object> editTree, String path) {
        String[] segments = path.split("\\.");
        Map<String, Object> node = editTree;
        for (int i = 0; i < segments.length - 1; i++) node = childNode(node, segments[i]);
        return writable(node, segments[segments.length - 1]);
    }

    // Each property's definition and the revision it's from: its own revision's, or for one that revision doesn't
    // have, the first newer one's.
    private record Defined(Map<UUID, StructuralDefinitions.Property> definitions, Map<UUID, Integer> revisionOf) {}

    private static Defined definitions(List<Latest> fromOwn) {
        Map<UUID, StructuralDefinitions.Property> definitions = new HashMap<>();
        Map<UUID, Integer> revisionOf = new HashMap<>();
        for (Latest r : fromOwn) {
            r.definitions().properties().forEach(p -> {
                if (definitions.putIfAbsent(p.id(), p) == null) revisionOf.put(p.id(), r.revision());
            });
        }
        return new Defined(definitions, revisionOf);
    }

    private record Contents(List<ItemEdit.Property> properties, List<ItemEdit.Group> groups) {}

    // The properties and groups the reader may read, as defined for editing; a deprecated property only while the item
    // holds it; a group only when something in it is shown. `editTree` is the permissions' edit (null: nothing writable).
    private Contents contents(List<AdminPropertyDefinitionView> properties, List<AdminPropertyGroupView> groups,
                              Defined definitions, @Nullable Set<UUID> readable,
                              @Nullable Map<String, Object> editTree, @Nullable Map<String, Object> held, Map<UUID, List<AllowedValue>> lists) {
        List<ItemEdit.Property> shown = new ArrayList<>();
        for (AdminPropertyDefinitionView p : properties) {
            StructuralDefinitions.Property d = definitions.definitions().get(p.id());
            if (d == null || (readable != null && !readable.contains(p.id()))) continue;
            boolean holds = held != null && held.get(p.name()) != null;
            if (d.usage() == PropertyUsage.DEPRECATED && !holds) continue;
            shown.add(new ItemEdit.Property(p.name(), d.type(), d.cardinality(), d.usage(), definitions.revisionOf().getOrDefault(p.id(), 0),
                    d.controlledListId() == null ? null : listValues(lists, d.controlledListId(), d.type()),
                    d.usage() != PropertyUsage.DEPRECATED && writable(editTree, p.name())));
        }
        List<ItemEdit.Group> shownGroups = new ArrayList<>();
        for (AdminPropertyGroupView g : groups) {
            Contents inside = contents(g.properties(), g.groups(), definitions, readable, childNode(editTree, g.name()), childValues(held, g.name()), lists);
            if (!inside.properties().isEmpty() || !inside.groups().isEmpty()) {
                shownGroups.add(new ItemEdit.Group(g.name(), inside.properties(), inside.groups()));
            }
        }
        return new Contents(shown, shownGroups);
    }

    // The permissions' edit tree (ProjectedItemPermissions): "scalars" lists the writable leaf names at this level, or "*".
    private static boolean writable(@Nullable Map<String, Object> node, String name) {
        if (node == null) return false;
        Object scalars = node.get(SCALARS);
        return scalars instanceof List<?> names && (names.contains("*") || names.contains(name));
    }

    @Nullable
    private static Map<String, Object> childNode(@Nullable Map<String, Object> node, String name) {
        return node == null ? null : childValues(node.get(GROUPS) instanceof Map<?, ?> groups ? cast(groups) : null, name);
    }

    // A group's values within an item's (or link's) projected properties.
    @Nullable
    private static Map<String, Object> childValues(@Nullable Map<String, Object> values, String name) {
        return values != null && values.get(name) instanceof Map<?, ?> nested ? cast(nested) : null;
    }

    @SuppressWarnings("unchecked")
    private static Map<String, Object> cast(Map<?, ?> map) {
        return (Map<String, Object>) map;
    }

    // What keeps `values` from meeting revision `r`, each as the requirement `r` makes, naming only readable properties.
    private static List<ProjectedConformance.Gap> gaps(Latest r, Map<UUID, Object> values, Map<UUID, String> currentNames,
                                                       @Nullable Set<UUID> readable) {
        Map<UUID, StructuralDefinitions.Property> defined = new HashMap<>();
        r.definitions().properties().forEach(p -> defined.put(p.id(), p));
        List<Problem> problems = r.definitions().problems(values, currentNames);
        return problems.stream().filter(g -> readable == null || readable.contains(g.propertyId())).filter(g -> defined.containsKey(g.propertyId()))
                .map(g -> {
                    StructuralDefinitions.Property p = defined.get(g.propertyId());
                    return new ProjectedConformance.Gap(currentNames.getOrDefault(p.id(), p.name()), g.kind(),
                            new ProjectedConformance.Requirement(p.type(), p.cardinality(), p.usage()), g.index());
                }).toList();
    }

    private static Map<UUID, String> names(Latest latest) {
        Map<UUID, String> names = new HashMap<>();
        latest.definitions().properties().forEach(p -> names.put(p.id(), p.name()));
        return names;
    }

    // Which of the revision's limits the count doesn't meet; null when it does.
    @Nullable
    private static ProjectedConformance.Limit unmet(Revision revision, int count) {
        if (revision.metBy(count)) return null;
        return !revision.minOnCreate() && count < revision.min() ? ProjectedConformance.Limit.MIN : ProjectedConformance.Limit.MAX;
    }

    // A perspective is seen by a reader who may read an item type at its far end (as its links are).
    private static boolean maySee(AdminSchemaView schema, Map<UUID, AdminItemLinkPerspectiveView> all, AdminItemLinkPerspectiveView p,
                                  UserGrantsView grants) {
        if (grants.isAdmin()) return true;
        UUID far = p.symmetric() ? p.id() : all.values().stream().filter(o -> o.linkId().equals(p.linkId()) && !o.id().equals(p.id()))
                .map(AdminItemLinkPerspectiveView::id).findFirst().orElse(null);
        return far != null && CardinalityRevisions.itemTypesWith(schema, far).stream().anyMatch(grants::mayReadItemType);
    }

    private static Set<UUID> readable(Map<UUID, Set<UUID>> grantsByCategory, Set<UUID> categoryIds) {
        Map<UUID, Set<UUID>> byCategory = new HashMap<>(grantsByCategory);
        byCategory.keySet().retainAll(categoryIds);
        return byCategory.values().stream().flatMap(Set::stream).collect(Collectors.toSet());
    }
}

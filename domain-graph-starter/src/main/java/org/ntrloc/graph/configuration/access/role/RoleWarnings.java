/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package org.ntrloc.graph.configuration.access.role;

import org.ntrloc.graph.configuration.access.lang.predicate.StringEqualsPredicate;
import org.ntrloc.graph.configuration.access.pipeline.CategoryPathFinder;
import org.ntrloc.graph.configuration.access.category.CategoryStoreReader;
import org.ntrloc.graph.configuration.access.role.Role.Kind;
import org.ntrloc.graph.configuration.access.role.Role.RoleLink;
import org.ntrloc.graph.configuration.schema.list.ControlledListService;
import org.ntrloc.graph.configuration.schema.type.SchemaService;
import org.ntrloc.graph.configuration.schema.PropertyCardinality;
import org.ntrloc.graph.configuration.schema.view.TargetEntityView;
import org.ntrloc.graph.configuration.schema.view.admin.AdminItemDefinitionView;
import org.ntrloc.graph.configuration.schema.view.admin.AdminItemLinkPerspectiveView;
import org.ntrloc.graph.configuration.schema.view.admin.AdminBinaryLinkView;
import org.ntrloc.graph.configuration.schema.view.admin.AdminLinkView;
import org.ntrloc.graph.configuration.schema.view.admin.AdminPropertyDefinitionView;
import org.ntrloc.graph.configuration.schema.view.admin.AdminSchemaView;
import org.ntrloc.graph.configuration.access.group.UserGroupStore;
import org.ntrloc.graph.security.identity.user.UserStore;
import org.ntrloc.graph.security.identity.user.UserStore.UserRecord;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

/**
 * What a role lets its holders reach but not see, for the admins setting it
 * up: a creator or editor role that links to items in categories (or of a type) none of a holder's roles read,
 * and a creator role whose items land, always or for some values, in categories a holder can't read.
 * <p>
 * Judged per person: a group's assignment is judged for each of its members (and its subgroups' members), with
 * every role each holds, so a member who reads the far categories through another role isn't counted. Admins see
 * everything and are left out. Warnings, never refusals: the fix is often a role not assigned yet.
 */
@Service
public class RoleWarnings {

    /**
     * One thing the role's holders under one assignment can't see: {@code message} says what, without naming who;
     * {@code affected} are the people it's true of (by display name), of {@code holders} people in all.
     *
     * @param principalType USER or USER_GROUP
     * @param principalId the principal
     * @param principalName the principal's name
     * @param message why
     * @param affected the people it is true of, by display name
     * @param holders how many people it is true of, in all
     */
    public record Warning(String principalType, UUID principalId, String principalName, String message, List<String> affected,
                          int holders) {}

    /**
     * Part of an item type no one sees: a CATEGORY (its items), PROPERTY, LINK_LIST or LINK_PROPERTY (of {@code
     * linkList}), BINARY_LINK or BINARY_LINK_PROPERTY (of the binary link {@code linkList}).
     *
     * @param kind what kind of part
     * @param name its name
     * @param linkList the link list or binary link it is part of
     * @param unheld whether some role includes it but none is assigned
     */
    public record Unseen(String kind, String name, @org.springframework.lang.Nullable String linkList, boolean unheld) {}

    private final RoleStoreReader roleReader;
    private final UserStore userStore;
    private final UserGroupStore userGroupStore;
    private final SchemaService schemaService;
    private final CategoryStoreReader categoryReader;
    private final CategoryPathFinder pathFinder;
    private final ControlledListService controlledLists;
    private final org.ntrloc.graph.configuration.access.pipeline.CategoryDecisionPipelineStoreReader pipelineReader;

    /**
     * Creates the warnings.
     *
     * @param roleReader reads roles
     * @param userStore names users
     * @param userGroupStore names groups
     * @param schemaService reads the schema
     * @param categoryReader reads categories
     * @param pathFinder finds what pipelines need
     * @param controlledLists reads controlled lists
     * @param pipelineReader live's pipelines
     */
    public RoleWarnings(RoleStoreReader roleReader, UserStore userStore, UserGroupStore userGroupStore, SchemaService schemaService,
                        CategoryStoreReader categoryReader, CategoryPathFinder pathFinder, ControlledListService controlledLists,
                        org.ntrloc.graph.configuration.access.pipeline.CategoryDecisionPipelineStoreReader pipelineReader) {
        this.pipelineReader = pipelineReader;
        this.roleReader = roleReader;
        this.userStore = userStore;
        this.userGroupStore = userGroupStore;
        this.schemaService = schemaService;
        this.categoryReader = categoryReader;
        this.pathFinder = pathFinder;
        this.controlledLists = controlledLists;
    }

    /**
     * What to judge by: live's, or a changeset's. The roles and who holds them; the categories there are; and, by item
     * type, the pipelines that decide an item's categories.
     *
     * @param roles the roles
     * @param assignments the assignments
     * @param categories the categories there are
     * @param pipelines the pipelines that decide categories, by item type
     */
    public record RoleSet(List<Role> roles, List<Role.Assignment> assignments, List<CategoryStoreReader.CategoryRecord> categories,
                          Map<UUID, List<org.ntrloc.graph.configuration.access.lang.Pipeline>> pipelines) {

        /**
         * The pipelines deciding an item type's categories.
         *
         * @param itemTypeId the item type
         * @return the pipelines
         */
        public List<org.ntrloc.graph.configuration.access.lang.Pipeline> pipelinesFor(UUID itemTypeId) {
            return pipelines.getOrDefault(itemTypeId, List.of());
        }
    }

    /**
     * What a role's holders can't see, as live has it.
     *
     * @param role the role
     * @return the warnings
     */
    public List<Warning> forRole(Role role) {
        return forRole(role, live());
    }

    /**
     * What a role's holders can't see, judged by a role set.
     *
     * @param role the role
     * @param roleSet what to judge by
     * @return the warnings
     */
    public List<Warning> forRole(Role role, RoleSet roleSet) {
        if (role.kind() == Kind.VIEWER) return List.of();
        Holdings holdings = new Holdings(roleSet.roles(), roleSet.assignments());
        AdminSchemaView schema = schemaService.getAdminSchema();
        AdminItemDefinitionView type = schema.items().stream().filter(i -> i.id().equals(role.itemTypeId())).findFirst().orElse(null);
        if (type == null) return List.of();

        List<Warning> warnings = new ArrayList<>();
        for (Role.Assignment assignment : roleSet.assignments().stream().filter(a -> a.roleId().equals(role.id())).toList()) {
            List<UserRecord> people = people(assignment);
            Map<String, List<String>> affectedByMessage = new LinkedHashMap<>();
            for (UserRecord person : people) {
                if (person.isAdmin()) continue;
                Sight sight = holdings.sightOf(person.id(), userGroupStore.getUserGroupIdsForUser(person.id()));
                for (String message : gaps(role, type, schema, sight, roleSet)) {
                    affectedByMessage.computeIfAbsent(message, k -> new ArrayList<>()).add(person.displayName());
                }
            }
            String name = name(assignment);
            affectedByMessage.forEach((message, affected) ->
                    warnings.add(new Warning(assignment.principalType(), assignment.principalId(), name, message, affected, people.size())));
        }
        return warnings;
    }

    /**
     * What of the type no viewer or editor role shows anyone.
     *
     * @param itemTypeId the item type
     * @return the parts
     */
    public List<Unseen> unseen(UUID itemTypeId) {
        return unseen(itemTypeId, live());
    }

    /**
     * What of the type no viewer or editor role shows anyone, judged by a role set.
     *
     * @param itemTypeId the item type
     * @param roleSet what to judge by
     * @return the parts
     */
    public List<Unseen> unseen(UUID itemTypeId, RoleSet roleSet) {
        AdminSchemaView schema = schemaService.getAdminSchema();
        Map<UUID, AdminItemDefinitionView> items = schema.items().stream().collect(Collectors.toMap(AdminItemDefinitionView::id, i -> i));
        AdminItemDefinitionView type = items.get(itemTypeId);
        if (type == null) return List.of();
        List<Role> seeing = roleSet.roles().stream().filter(r -> r.itemTypeId().equals(itemTypeId) && r.kind() != Kind.CREATOR).toList();
        Set<UUID> heldIds = roleSet.assignments().stream().map(Role.Assignment::roleId).collect(Collectors.toSet());
        Covered held = covered(seeing.stream().filter(r -> heldIds.contains(r.id())).toList(), type, schema);
        Covered any = covered(seeing, type, schema);

        List<Unseen> unseen = new ArrayList<>();
        Set<UUID> scopes = categoryScopes(type, items);
        roleSet.categories().stream()
                .filter(c -> !"LINK_PERSPECTIVE".equals(c.scopeKind()) && scopes.contains(c.scopeId()))
                .filter(c -> !held.categories().contains(c.id()))
                .forEach(c -> unseen.add(new Unseen("CATEGORY", c.name(), null, any.categories().contains(c.id()))));
        RolePropertyLeaves.allLeaves(type.properties(), type.groups()).values().stream()
                .filter(p -> !held.properties().contains(p.id()))
                .forEach(p -> unseen.add(new Unseen("PROPERTY", p.name(), null, any.properties().contains(p.id()))));
        unseenBinaryLinks(type, schema, held, any, unseen);
        if (type.links() == null) return unseen;
        Map<UUID, AdminLinkView> linkTypes = schema.links().stream().collect(Collectors.toMap(AdminLinkView::id, l -> l));
        type.links().forEach((list, ends) -> ends.forEach(end -> {
            if (!held.linkLists().contains(end.id())) {
                unseen.add(new Unseen("LINK_LIST", list, null, any.linkLists().contains(end.id())));
                return;
            }
            AdminLinkView linkType = linkTypes.get(end.linkId());
            if (linkType == null) return;
            RolePropertyLeaves.allLeaves(linkType.properties(), linkType.groups()).values().stream()
                    .filter(p -> !held.linkProperties().contains(end.id() + "/" + p.id()))
                    .forEach(p -> unseen.add(new Unseen("LINK_PROPERTY", p.name(), list, any.linkProperties().contains(end.id() + "/" + p.id()))));
        }));
        return unseen;
    }

    /** The type's binary links, and their properties, no held role shows. */
    private static void unseenBinaryLinks(AdminItemDefinitionView type, AdminSchemaView schema, Covered held, Covered any, List<Unseen> unseen) {
        Map<UUID, AdminBinaryLinkView> linkTypes = schema.binaryLinks().stream().collect(Collectors.toMap(AdminBinaryLinkView::id, l -> l));
        type.binaryLinks().forEach((name, perspective) -> {
            if (!held.binaryLinks().contains(perspective.id())) {
                unseen.add(new Unseen("BINARY_LINK", name, null, any.binaryLinks().contains(perspective.id())));
                return;
            }
            AdminBinaryLinkView linkType = linkTypes.get(perspective.linkId());
            if (linkType == null) return;
            RolePropertyLeaves.allLeaves(linkType.properties(), linkType.groups()).values().stream()
                    .filter(p -> !held.binaryLinkProperties().contains(perspective.id() + "/" + p.id()))
                    .forEach(p -> unseen.add(new Unseen("BINARY_LINK_PROPERTY", p.name(), name,
                            any.binaryLinkProperties().contains(perspective.id() + "/" + p.id()))));
        });
    }

    /**
     * What some of these roles show: categories, property leaves, link lists, link properties (list/property), binary
     * links, and binary link properties (binary link/property).
     */
    private record Covered(Set<UUID> categories, Set<UUID> properties, Set<UUID> linkLists, Set<String> linkProperties,
                           Set<UUID> binaryLinks, Set<String> binaryLinkProperties) {}

    private static Covered covered(List<Role> roles, AdminItemDefinitionView type, AdminSchemaView schema) {
        Covered covered = new Covered(new java.util.HashSet<>(), new java.util.HashSet<>(), new java.util.HashSet<>(), new java.util.HashSet<>(),
                new java.util.HashSet<>(), new java.util.HashSet<>());
        Map<UUID, AdminBinaryLinkView> binaryLinkTypes = schema.binaryLinks().stream()
                .collect(Collectors.toMap(AdminBinaryLinkView::id, l -> l));
        Map<UUID, UUID> binaryLinkTypeOf = new HashMap<>();
        type.binaryLinks().values().forEach(p -> binaryLinkTypeOf.put(p.id(), p.linkId()));
        Map<UUID, AdminLinkView> linkTypes = schema.links().stream().collect(Collectors.toMap(AdminLinkView::id, l -> l));
        Map<UUID, UUID> linkTypeOf = new HashMap<>();
        if (type.links() != null) type.links().values().forEach(ends -> ends.forEach(p -> linkTypeOf.put(p.id(), p.linkId())));
        for (Role role : roles) {
            if (role.categoryIds().isEmpty()) continue;
            covered.categories().addAll(role.categoryIds());
            covered.properties().addAll(RolePropertyLeaves.leaves(role.properties(), type.properties(), type.groups()));
            for (RoleLink link : role.links()) {
                covered.linkLists().add(link.perspectiveId());
                AdminLinkView linkType = linkTypes.get(linkTypeOf.get(link.perspectiveId()));
                if (linkType == null) continue;
                List<Role.RoleProperty> all = new ArrayList<>(link.properties());
                all.addAll(link.addProperties());
                RolePropertyLeaves.leaves(all, linkType.properties(), linkType.groups())
                        .forEach(id -> covered.linkProperties().add(link.perspectiveId() + "/" + id));
            }
            for (Role.RoleBinaryLink link : role.binaryLinks()) {
                covered.binaryLinks().add(link.perspectiveId());
                AdminBinaryLinkView linkType = binaryLinkTypes.get(binaryLinkTypeOf.get(link.perspectiveId()));
                if (linkType == null) continue;
                List<Role.RoleProperty> all = new ArrayList<>(link.properties());
                all.addAll(link.addProperties());
                RolePropertyLeaves.leaves(all, linkType.properties(), linkType.groups())
                        .forEach(id -> covered.binaryLinkProperties().add(link.perspectiveId() + "/" + id));
            }
        }
        return covered;
    }

    /** The type, its supertypes, and their traits: where its categories may come from. */
    private static Set<UUID> categoryScopes(AdminItemDefinitionView type, Map<UUID, AdminItemDefinitionView> items) {
        Set<UUID> scopes = new LinkedHashSet<>();
        AdminItemDefinitionView current = type;
        while (current != null && scopes.add(current.id())) {
            current.traits().forEach(t -> scopes.add(t.id()));
            current = current.supertypeId() == null ? null : items.get(current.supertypeId());
        }
        return scopes;
    }

    /**
     * Live's roles, assignments, categories and pipelines.
     *
     * @return the role set
     */
    public RoleSet live() {
        Map<UUID, List<org.ntrloc.graph.configuration.access.lang.Pipeline>> pipelines = new HashMap<>();
        pipelineReader.getAllPipelines()
                .forEach(p -> pipelines.computeIfAbsent(p.itemTypeId(), k -> new ArrayList<>()).add(p.pipeline()));
        return new RoleSet(roleReader.getAllRoles(), roleReader.getAllAssignments(), categoryReader.getAllCategories(), pipelines);
    }

    // --- What one person can't see of what the role lets them do ---

    private List<String> gaps(Role role, AdminItemDefinitionView type, AdminSchemaView schema, Sight sight, RoleSet roleSet) {
        List<String> gaps = new ArrayList<>();
        if (role.kind() == Kind.CREATOR) createGap(type, sight, roleSet).ifPresent(gaps::add);
        Map<UUID, RoleLink> links = new LinkedHashMap<>();
        role.links().stream().filter(l -> role.kind() == Kind.CREATOR || l.canAdd()).forEach(l -> links.put(l.perspectiveId(), l));
        if (role.kind() == Kind.CREATOR) requiredPerspectives(type).forEach(p -> links.putIfAbsent(p, null));
        links.forEach((perspectiveId, link) -> linkGap(type, schema, perspectiveId, link, sight, roleSet).ifPresent(gaps::add));
        return gaps;
    }

    /** The categories its items can land in, against those the person reads. */
    private java.util.Optional<String> createGap(AdminItemDefinitionView type, Sight sight, RoleSet roleSet) {
        Set<UUID> given = CategoryPathFinder.categoriesGiven(roleSet.pipelinesFor(type.id()));
        Set<UUID> unread = new LinkedHashSet<>(given);
        unread.removeAll(sight.categories());
        if (given.isEmpty() || unread.size() == given.size()) {
            return java.util.Optional.of("won't see any " + type.name() + " they create: "
                    + (given.isEmpty() ? "it's given no category" : "none of their roles see " + quoted(given, roleSet)));
        }
        if (unread.isEmpty()) return java.util.Optional.empty();
        List<String> whens = new ArrayList<>();
        for (UUID category : unread) {
            String when = when(type, category, roleSet);
            whens.add(quoted(Set.of(category), roleSet) + (when.isEmpty() ? "" : " (" + when + ")"));
        }
        return java.util.Optional.of("won't see a " + type.name() + " they create when it's in " + String.join(" or ", whens)
                + ", which none of their roles see");
    }

    /** The items a link list reaches, against what the person reads. */
    private java.util.Optional<String> linkGap(AdminItemDefinitionView type, AdminSchemaView schema, UUID perspectiveId,
                                               RoleLink link, Sight sight, RoleSet roleSet) {
        String list = listName(type, perspectiveId);
        if (link != null && !link.farCategoryIds().isEmpty()) {
            Set<UUID> unread = new LinkedHashSet<>(link.farCategoryIds());
            unread.removeAll(sight.categories());
            if (unread.isEmpty()) return java.util.Optional.empty();
            return java.util.Optional.of("can link a " + type.name() + " through '" + list + "' to items in " + quoted(unread, roleSet)
                    + ", which none of their roles see");
        }
        List<AdminItemDefinitionView> farTypes = farTypes(type, perspectiveId, schema);
        if (farTypes.isEmpty() || farTypes.stream().anyMatch(t -> sight.types().contains(t.id()))) return java.util.Optional.empty();
        return java.util.Optional.of("can link a " + type.name() + " through '" + list + "' to "
                + farTypes.stream().map(t -> "a " + t.name()).collect(Collectors.joining(" or "))
                + ", but none of their roles see any");
    }

    /** "owner is Education": the values that put a new item in the category, where the pipeline says so plainly. */
    private String when(AdminItemDefinitionView type, UUID category, RoleSet roleSet) {
        Map<UUID, AdminPropertyDefinitionView> properties = new HashMap<>();
        RolePropertyLeaves.allLeaves(type.properties(), type.groups()).values().forEach(p -> properties.put(p.id(), p));
        List<CategoryPathFinder.Path> paths = pathFinder.pathsTo(roleSet.pipelinesFor(type.id()), Set.of(category), Map.of(),
                id -> candidates(properties.get(id)), (id, value) -> true);
        return paths.stream().map(path -> path.steps().stream()
                        .map(step -> {
                            AdminPropertyDefinitionView p = properties.get(step.propertyId());
                            String name = p == null ? "?" : p.name();
                            return step.predicate() instanceof StringEqualsPredicate ? name + " is " + step.value()
                                    : name + " is, e.g., " + step.value();
                        })
                        .collect(Collectors.joining(" and ")))
                .filter(s -> !s.isEmpty()).collect(Collectors.joining(", or "));
    }

    private List<Object> candidates(AdminPropertyDefinitionView property) {
        if (property == null || property.controlledListId() == null) return List.of();
        List<Object> values = controlledLists.getValues(property.controlledListId(), property.type()).stream().map(v -> v.value()).toList();
        if (property.cardinality() == PropertyCardinality.SINGLE) return values;
        return values.stream().<Object>map(List::of).toList();
    }

    // --- Who holds the role, and what each person reads ---

    private List<UserRecord> people(Role.Assignment assignment) {
        if ("USER".equals(assignment.principalType())) {
            return userStore.findUserById(assignment.principalId()).map(List::of).orElse(List.of());
        }
        Map<UUID, UserRecord> people = new LinkedHashMap<>();
        for (UUID group : userGroupStore.subtreeOf(assignment.principalId())) {
            userGroupStore.listUserGroupMembers(group).forEach(u -> people.putIfAbsent(u.id(), u));
        }
        return List.copyOf(people.values());
    }

    private String name(Role.Assignment assignment) {
        if ("USER".equals(assignment.principalType())) {
            return userStore.findUserById(assignment.principalId()).map(UserRecord::displayName).orElse("?");
        }
        return userGroupStore.findUserGroupById(assignment.principalId()).map(UserGroupStore.UserGroupRecord::name).orElse("?");
    }

    /** What a person reads: the categories of their viewer and editor roles, and the types those roles are on. */
    private record Sight(Set<UUID> categories, Set<UUID> types) {}

    private record Holdings(List<Role> roles, Map<UUID, List<Role.Assignment>> assignmentsByRole) {

        Holdings(List<Role> roles, List<Role.Assignment> assignments) {
            this(roles, assignments.stream().collect(Collectors.groupingBy(Role.Assignment::roleId)));
        }

        Sight sightOf(UUID userId, Set<UUID> groupIds) {
            Set<UUID> categories = new LinkedHashSet<>();
            Set<UUID> types = new LinkedHashSet<>();
            for (Role role : roles) {
                if (role.kind() != Kind.CREATOR && heldBy(role, userId, groupIds)) {
                    categories.addAll(role.categoryIds());
                    types.add(role.itemTypeId());
                }
            }
            return new Sight(Collections.unmodifiableSet(categories), Collections.unmodifiableSet(types));
        }

        private boolean heldBy(Role role, UUID userId, Set<UUID> groupIds) {
            return assignmentsByRole.getOrDefault(role.id(), List.of()).stream().anyMatch(a ->
                    "USER".equals(a.principalType()) ? a.principalId().equals(userId) : groupIds.contains(a.principalId()));
        }
    }

    // --- The schema ---

    private static List<UUID> requiredPerspectives(AdminItemDefinitionView type) {
        if (type.links() == null) return List.of();
        return type.links().values().stream().flatMap(List::stream)
                .filter(p -> p.minCardinality() != null && p.minCardinality() > 0).map(AdminItemLinkPerspectiveView::id).toList();
    }

    private static List<AdminItemDefinitionView> farTypes(AdminItemDefinitionView type, UUID perspectiveId, AdminSchemaView schema) {
        if (type.links() == null) return List.of();
        AdminItemLinkPerspectiveView end = type.links().values().stream().flatMap(List::stream)
                .filter(p -> p.id().equals(perspectiveId)).findFirst().orElse(null);
        if (end == null) return List.of();
        List<AdminItemDefinitionView> types = new ArrayList<>();
        for (TargetEntityView target : end.targets()) {
            if (!"item".equals(target.kind())) continue;
            schema.items().stream().filter(i -> i.name().equals(target.name()) && !i.abstractType()).findFirst().ifPresent(types::add);
        }
        return types;
    }

    private static String listName(AdminItemDefinitionView type, UUID perspectiveId) {
        if (type.links() == null) return "?";
        return type.links().entrySet().stream()
                .filter(e -> e.getValue().stream().anyMatch(p -> p.id().equals(perspectiveId)))
                .map(Map.Entry::getKey).findFirst().orElse("?");
    }

    private static String quoted(Set<UUID> categories, RoleSet roleSet) {
        Map<UUID, String> names = new HashMap<>();
        roleSet.categories().forEach(c -> names.put(c.id(), c.name()));
        return categories.stream().map(id -> "'" + names.getOrDefault(id, "?") + "'").collect(Collectors.joining(" or "));
    }
}

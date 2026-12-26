/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package org.ntrloc.graph.configuration.access;

import org.ntrloc.graph.configuration.access.role.RolePropertyLeaves;
import org.ntrloc.graph.configuration.access.role.RoleWarnings;
import org.ntrloc.graph.configuration.access.category.CategoryStoreReader;
import org.ntrloc.graph.configuration.access.role.Role;
import org.ntrloc.graph.configuration.access.role.Role.Kind;
import org.ntrloc.graph.configuration.schema.type.SchemaService;
import org.ntrloc.graph.configuration.schema.view.admin.AdminItemDefinitionView;
import org.ntrloc.graph.configuration.schema.view.admin.AdminPropertyDefinitionView;
import org.ntrloc.graph.configuration.schema.view.admin.AdminSchemaView;
import org.springframework.lang.Nullable;
import org.springframework.stereotype.Component;

import java.util.Comparator;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

/**
 * What a set of roles lets its holder do, as facts that can be compared: one person's held roles under live and under a
 * changeset give two sets, whose difference is what the changeset gains or loses them. A fact is coarse on purpose --
 * what an admin would say ("sees Products in 'Trade Product'", "edits a Product's 'owner'"), not each compiled grant.
 */
@Component
public class AccessFacts {

    private static final String ITEMS_IN = " items in ";
    private static final String QUOTE_LINKS = "' links";
    private static final String SEES_A = "sees a ";
    private static final String QUOTE_BINARIES = "' binaries";

    /** What a fact is about. */
    public enum What {
        /** Sees items of the type in the category. */
        SEES,
        /** Edits items of the type in the category. */
        EDITS,
        /** Deletes items of the type in the category. */
        DELETES,
        /** Creates items of the type. */
        CREATES,
        /** Reads a property of the type's items (in any category it sees). */
        READS_PROPERTY,
        /** Writes a property of the type's items (in any category it edits). */
        WRITES_PROPERTY,
        /** Sees a link list's links. */
        SEES_LINKS,
        /** Adds links to a link list. */
        ADDS_LINKS,
        /** Removes links from a link list. */
        REMOVES_LINKS,
        /** Sees the binaries the type's items hold through a binary link. */
        SEES_BINARIES,
        /** Attaches binaries through a binary link. */
        ATTACHES_BINARIES,
        /** Detaches binaries from a binary link. */
        DETACHES_BINARIES
    }

    /**
     * One thing a holder may do. Only the ids its kind is about are set.
     *
     * @param kind what kind of fact
     * @param itemTypeId the item type
     * @param categoryId the category, if it is about one
     * @param propertyId the property, if it is about one
     * @param perspectiveId the perspective, if it is about one
     */
    public record Fact(What kind, UUID itemTypeId, @Nullable UUID categoryId, @Nullable UUID propertyId, @Nullable UUID perspectiveId) {}

    private final SchemaService schemaService;
    private final CategoryStoreReader categories;

    /**
     * Creates the facts.
     *
     * @param schemaService reads the schema
     * @param categories reads categories
     */
    public AccessFacts(SchemaService schemaService, CategoryStoreReader categories) {
        this.schemaService = schemaService;
        this.categories = categories;
    }

    /**
     * The roles of the set a user holds: directly, or through one of their groups (and the groups above them).
     *
     * @param roleSet the roles
     * @param userId the user
     * @param groupIds the groups they are in
     * @return the roles held
     */
    public static List<Role> held(RoleWarnings.RoleSet roleSet, UUID userId, Set<UUID> groupIds) {
        Set<UUID> heldIds = roleSet.assignments().stream()
                .filter(a -> "USER".equals(a.principalType()) ? a.principalId().equals(userId) : groupIds.contains(a.principalId()))
                .map(Role.Assignment::roleId).collect(Collectors.toSet());
        return roleSet.roles().stream().filter(r -> heldIds.contains(r.id())).toList();
    }

    /**
     * What the roles let their holder do.
     *
     * @param roles the roles
     * @return the facts
     */
    public Set<Fact> of(List<Role> roles) {
        Map<UUID, AdminItemDefinitionView> types = schemaService.getAdminSchema().items().stream()
                .collect(Collectors.toMap(AdminItemDefinitionView::id, t -> t));
        Set<Fact> facts = new LinkedHashSet<>();
        for (Role role : roles) {
            AdminItemDefinitionView type = types.get(role.itemTypeId());
            if (type != null) addFacts(role, type, facts);
        }
        return facts;
    }

    /** One role's facts. A creator role only creates; a viewer or editor role covers nothing without a category. */
    private static void addFacts(Role role, AdminItemDefinitionView type, Set<Fact> facts) {
        UUID t = type.id();
        if (role.kind() == Kind.CREATOR) {
            facts.add(new Fact(What.CREATES, t, null, null, null));
            return;
        }
        boolean editor = role.kind() == Kind.EDITOR;
        addCategoryFacts(role, t, editor, facts);
        if (role.categoryIds().isEmpty()) return;
        for (UUID property : RolePropertyLeaves.leaves(role.properties(), type.properties(), type.groups())) {
            facts.add(new Fact(What.READS_PROPERTY, t, null, property, null));
            if (editor) facts.add(new Fact(What.WRITES_PROPERTY, t, null, property, null));
        }
        addLinkFacts(role, t, editor, facts);
        for (Role.RoleBinaryLink link : role.binaryLinks()) {
            facts.add(new Fact(What.SEES_BINARIES, t, null, null, link.perspectiveId()));
            if (editor && link.canAdd()) facts.add(new Fact(What.ATTACHES_BINARIES, t, null, null, link.perspectiveId()));
            if (editor && link.canRemove()) facts.add(new Fact(What.DETACHES_BINARIES, t, null, null, link.perspectiveId()));
        }
    }

    private static void addCategoryFacts(Role role, UUID t, boolean editor, Set<Fact> facts) {
        for (UUID category : role.categoryIds()) {
            facts.add(new Fact(What.SEES, t, category, null, null));
            if (editor) facts.add(new Fact(What.EDITS, t, category, null, null));
            if (editor && role.canDelete()) facts.add(new Fact(What.DELETES, t, category, null, null));
        }
    }

    private static void addLinkFacts(Role role, UUID t, boolean editor, Set<Fact> facts) {
        for (Role.RoleLink link : role.links()) {
            facts.add(new Fact(What.SEES_LINKS, t, null, null, link.perspectiveId()));
            if (editor && link.canAdd()) facts.add(new Fact(What.ADDS_LINKS, t, null, null, link.perspectiveId()));
            if (editor && link.canRemove()) facts.add(new Fact(What.REMOVES_LINKS, t, null, null, link.perspectiveId()));
        }
    }

    /**
     * Facts in words, in a stable order: "sees Product items in 'Trade Product'".
     *
     * @param facts the facts
     * @return the words
     */
    public List<String> describe(Set<Fact> facts) {
        Set<UUID> categoryIds = facts.stream().map(Fact::categoryId).filter(java.util.Objects::nonNull).collect(Collectors.toSet());
        return describe(facts, categoryIds.isEmpty() ? Map.of() : categories.getCategoryNames(categoryIds));
    }

    /**
     * As above, naming categories from these names (live's and a changeset's, say).
     *
     * @param facts the facts
     * @param categoryNames category names, by id
     * @return the words
     */
    public List<String> describe(Set<Fact> facts, Map<UUID, String> categoryNames) {
        AdminSchemaView schema = schemaService.getAdminSchema();
        Map<UUID, AdminItemDefinitionView> types = schema.items().stream().collect(Collectors.toMap(AdminItemDefinitionView::id, t -> t));
        return facts.stream()
                .sorted(Comparator.comparing((Fact f) -> typeName(types, f.itemTypeId())).thenComparing(f -> f.kind().ordinal()))
                .map(f -> words(f, types.get(f.itemTypeId()), typeName(types, f.itemTypeId()), categoryNames))
                .toList();
    }

    private static String words(Fact f, @Nullable AdminItemDefinitionView type, String typeName, Map<UUID, String> categoryNames) {
        String category = f.categoryId() == null ? "" : "'" + categoryNames.getOrDefault(f.categoryId(), "?") + "'";
        return switch (f.kind()) {
            case SEES -> "sees " + typeName + ITEMS_IN + category;
            case EDITS -> "edits " + typeName + ITEMS_IN + category;
            case DELETES -> "deletes " + typeName + ITEMS_IN + category;
            case CREATES -> "creates " + typeName + " items";
            case READS_PROPERTY -> SEES_A + typeName + "'s '" + propertyName(type, f.propertyId()) + "'";
            case WRITES_PROPERTY -> "edits a " + typeName + "'s '" + propertyName(type, f.propertyId()) + "'";
            case SEES_LINKS -> SEES_A + typeName + "'s '" + listName(type, f.perspectiveId()) + QUOTE_LINKS;
            case ADDS_LINKS -> "adds a " + typeName + "'s '" + listName(type, f.perspectiveId()) + QUOTE_LINKS;
            case REMOVES_LINKS -> "removes a " + typeName + "'s '" + listName(type, f.perspectiveId()) + QUOTE_LINKS;
            case SEES_BINARIES -> SEES_A + typeName + "'s '" + binaryLinkName(type, f.perspectiveId()) + QUOTE_BINARIES;
            case ATTACHES_BINARIES -> "attaches a " + typeName + "'s '" + binaryLinkName(type, f.perspectiveId()) + QUOTE_BINARIES;
            case DETACHES_BINARIES -> "detaches a " + typeName + "'s '" + binaryLinkName(type, f.perspectiveId()) + QUOTE_BINARIES;
        };
    }

    private static String typeName(Map<UUID, AdminItemDefinitionView> types, UUID id) {
        AdminItemDefinitionView type = types.get(id);
        return type == null ? "?" : type.name();
    }

    private static String propertyName(@Nullable AdminItemDefinitionView type, UUID propertyId) {
        if (type == null) return "?";
        AdminPropertyDefinitionView p = RolePropertyLeaves.allLeaves(type.properties(), type.groups()).get(propertyId);
        return p == null ? "?" : p.name();
    }

    private static String binaryLinkName(@Nullable AdminItemDefinitionView type, UUID perspectiveId) {
        if (type == null) return "?";
        return type.binaryLinks().entrySet().stream().filter(e -> e.getValue().id().equals(perspectiveId))
                .map(Map.Entry::getKey).findFirst().orElse("?");
    }

    private static String listName(@Nullable AdminItemDefinitionView type, UUID perspectiveId) {
        if (type == null || type.links() == null) return "?";
        return type.links().entrySet().stream().filter(e -> e.getValue().stream().anyMatch(p -> p.id().equals(perspectiveId)))
                .map(Map.Entry::getKey).findFirst().orElse("?");
    }
}

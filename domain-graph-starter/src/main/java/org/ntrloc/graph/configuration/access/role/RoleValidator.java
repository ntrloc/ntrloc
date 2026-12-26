/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package org.ntrloc.graph.configuration.access.role;

import org.ntrloc.graph.configuration.access.category.CategoryStoreReader;
import org.ntrloc.graph.configuration.access.category.CategoryStoreReader.CategoryRecord;
import org.ntrloc.graph.configuration.access.role.Role.Kind;
import org.ntrloc.graph.configuration.access.role.Role.RoleBinaryLink;
import org.ntrloc.graph.configuration.access.role.Role.RoleLink;
import org.ntrloc.graph.configuration.access.role.Role.RoleProperty;
import org.ntrloc.graph.configuration.schema.list.AllowedControlledListValue;
import org.ntrloc.graph.configuration.schema.list.ControlledListService;
import org.ntrloc.graph.configuration.schema.list.ControlledListValues;
import org.ntrloc.graph.configuration.schema.type.SchemaService;
import org.ntrloc.graph.configuration.schema.PropertyCardinality;
import org.ntrloc.graph.configuration.schema.view.TargetEntityView;
import org.ntrloc.graph.configuration.schema.view.admin.AdminBinaryLinkPerspectiveView;
import org.ntrloc.graph.configuration.schema.view.admin.AdminBinaryLinkView;
import org.ntrloc.graph.configuration.schema.view.admin.AdminItemDefinitionView;
import org.ntrloc.graph.configuration.schema.view.admin.AdminItemLinkPerspectiveView;
import org.ntrloc.graph.configuration.schema.view.admin.AdminLinkView;
import org.ntrloc.graph.configuration.schema.view.admin.AdminPropertyDefinitionView;
import org.ntrloc.graph.configuration.schema.view.admin.AdminPropertyGroupView;
import org.ntrloc.graph.configuration.schema.view.admin.AdminSchemaView;
import org.ntrloc.graph.configuration.schema.view.admin.AdminStateMachineView;
import org.ntrloc.graph.configuration.schema.view.admin.AdminTraitDefinitionView;
import org.springframework.stereotype.Component;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

/**
 * What a role may contain, checked against the schema, the categories and the controlled lists as they are now. Every
 * problem is reported at once, each with the part of the role it's about, so an editor can show it beside the field.
 */
@Component
public class RoleValidator {

    private static final String PATH_TRANSITIONS = "transitions";
    private static final String INCLUDED_TWICE = "included more than once";
    private static final String PATH_ALLOWED_VALUES = ".allowedValues";
    private static final String PATH_ADD_PROPERTIES = ".addProperties";
    private static final String PATH_PROPERTIES = ".properties";
    private static final String PATH_CATEGORIES = "categories";

    /**
     * One thing wrong with a role: where (e.g. {@code properties[1].allowedValues}) and why.
     *
     * @param path where, e.g. {@code properties[1].allowedValues}
     * @param message why
     */
    public record Problem(String path, String message) {}

    /** A role that can't be saved as it is, with everything wrong with it. */
    public static class InvalidRoleException extends RuntimeException {
        private final transient List<Problem> problems;

        /**
         * Creates the exception.
         *
         * @param problems the problems
         */
        public InvalidRoleException(List<Problem> problems) {
            super("invalid role: " + problems.stream().map(p -> p.path() + ": " + p.message()).collect(Collectors.joining("; ")));
            this.problems = List.copyOf(problems);
        }

        /**
         * What's wrong.
         *
         * @return the problems
         */
        public List<Problem> problems() {
            return problems;
        }
    }

    private static final JsonMapper JSON = JsonMapper.builder().build();

    private final SchemaService schemaService;
    private final CategoryStoreReader categoryReader;
    private final ControlledListService controlledListService;

    /**
     * Creates the validator.
     *
     * @param schemaService reads the schema
     * @param categoryReader reads categories
     * @param controlledListService checks controlled-list values
     */
    public RoleValidator(SchemaService schemaService, CategoryStoreReader categoryReader, ControlledListService controlledListService) {
        this.schemaService = schemaService;
        this.categoryReader = categoryReader;
        this.controlledListService = controlledListService;
    }

    /**
     * Throws {@link InvalidRoleException} listing every problem; returns quietly when there are none.
     *
     * @param role the role
     */
    public void validate(Role role) {
        List<Problem> problems = check(role);
        if (!problems.isEmpty()) throw new InvalidRoleException(problems);
    }

    /**
     * Everything wrong with a role, against live's schema and categories.
     *
     * @param role the role
     * @return the problems
     */
    public List<Problem> check(Role role) {
        return check(role, schemaService.getAdminSchema());
    }

    /**
     * Against these categories: a changeset's, rather than live's.
     *
     * @param role the role
     * @param categories the categories
     * @return the problems
     */
    public List<Problem> check(Role role, List<CategoryRecord> categories) {
        return check(role, schemaService.getAdminSchema(), categories);
    }

    /**
     * Against this schema: the one a schema change is about to leave (RoleService), rather than the live one.
     *
     * @param role the role
     * @param schema the schema
     * @return the problems
     */
    public List<Problem> check(Role role, AdminSchemaView schema) {
        return check(role, schema, categoryReader.getAllCategories());
    }

    private List<Problem> check(Role role, AdminSchemaView schema, List<CategoryRecord> categories) {
        List<Problem> problems = new ArrayList<>();
        if (role.name() == null || role.name().isBlank()) problems.add(new Problem("name", "a role needs a name"));

        Optional<AdminItemDefinitionView> type = schema.items().stream().filter(i -> i.id().equals(role.itemTypeId())).findFirst();
        if (type.isEmpty()) {
            problems.add(new Problem("itemTypeId", "no such item type"));
            return problems;
        }
        Context context = new Context(schema, categories);

        checkKind(role, problems);
        checkCategories(role.categoryIds(), context.categoryScopes(type.get()), context, PATH_CATEGORIES, problems);
        checkProperties(role.kind(), role.properties(), contents(type.get().properties(), type.get().groups()), "properties", problems);
        checkLinks(role, type.get(), context, problems);
        checkBinaryLinks(role, type.get(), context, problems);
        checkStateMachines(role, type.get(), problems);
        return problems;
    }

    // --- What each kind may have ---

    private static void checkKind(Role role, List<Problem> problems) {
        switch (role.kind()) {
            case VIEWER -> {
                requireCategories(role, problems);
                if (!role.transitionIds().isEmpty() || !role.stateMachineStartIds().isEmpty()) {
                    problems.add(new Problem(PATH_TRANSITIONS, "only editor roles may execute transitions or start state machines"));
                }
            }
            case EDITOR -> requireCategories(role, problems);
            case CREATOR -> {
                if (!role.categoryIds().isEmpty()) {
                    problems.add(new Problem(PATH_CATEGORIES, "a creator role has no categories: the item doesn't exist yet"));
                }
                if (!role.transitionIds().isEmpty() || !role.stateMachineStartIds().isEmpty()) {
                    problems.add(new Problem(PATH_TRANSITIONS, "only editor roles may execute transitions or start state machines"));
                }
            }
        }
        if (role.canDelete() && role.kind() != Kind.EDITOR) {
            problems.add(new Problem("canDelete", "only editor roles may delete"));
        }
    }

    private static void requireCategories(Role role, List<Problem> problems) {
        if (role.categoryIds().isEmpty()) {
            String kind = role.kind() == Kind.EDITOR ? "an editor" : "a " + role.kind().name().toLowerCase();
            problems.add(new Problem(PATH_CATEGORIES, kind + " role needs at least one category"));
        }
    }

    // --- Categories ---

    private static void checkCategories(Set<UUID> categoryIds, Set<UUID> allowedScopes, Context context, String path,
                                        List<Problem> problems) {
        for (UUID categoryId : categoryIds) {
            CategoryRecord category = context.categories().get(categoryId);
            if (category == null) {
                problems.add(new Problem(path, "no such category: " + categoryId));
            } else if ("LINK_PERSPECTIVE".equals(category.scopeKind()) || !allowedScopes.contains(category.scopeId())) {
                problems.add(new Problem(path, "category '" + category.name() + "' doesn't belong to this item type"));
            }
        }
    }

    // --- Properties ---

    private record Contents(Map<UUID, AdminPropertyDefinitionView> properties, Set<UUID> groups) {}

    private static Contents contents(List<AdminPropertyDefinitionView> properties, List<AdminPropertyGroupView> groups) {
        Map<UUID, AdminPropertyDefinitionView> byId = new HashMap<>();
        Set<UUID> groupIds = new HashSet<>();
        properties.forEach(p -> byId.put(p.id(), p));
        collectGroups(groups, byId, groupIds);
        return new Contents(byId, groupIds);
    }

    private static void collectGroups(List<AdminPropertyGroupView> groups, Map<UUID, AdminPropertyDefinitionView> properties,
                                      Set<UUID> groupIds) {
        for (AdminPropertyGroupView group : groups) {
            groupIds.add(group.id());
            group.properties().forEach(p -> properties.put(p.id(), p));
            collectGroups(group.groups(), properties, groupIds);
        }
    }

    private void checkProperties(Kind kind, List<RoleProperty> roleProperties, Contents contents, String path, List<Problem> problems) {
        Set<UUID> seen = new HashSet<>();
        for (int i = 0; i < roleProperties.size(); i++) {
            RoleProperty roleProperty = roleProperties.get(i);
            String at = path + "[" + i + "]";
            UUID id = roleProperty.propertyId() != null ? roleProperty.propertyId() : roleProperty.propertyGroupId();
            if (!seen.add(id)) problems.add(new Problem(at, INCLUDED_TWICE));

            if (roleProperty.propertyGroupId() != null) checkGroup(roleProperty, contents, at, problems);
            else checkProperty(kind, roleProperty, contents, at, problems);
        }
    }

    private void checkProperty(Kind kind, RoleProperty roleProperty, Contents contents, String at, List<Problem> problems) {
        AdminPropertyDefinitionView property = contents.properties().get(roleProperty.propertyId());
        if (property == null) problems.add(new Problem(at, "no such property here"));
        else checkValues(kind, roleProperty, property, at, problems);
    }

    private static void checkGroup(RoleProperty roleProperty, Contents contents, String at, List<Problem> problems) {
        if (!contents.groups().contains(roleProperty.propertyGroupId())) {
            problems.add(new Problem(at, "no such property group here"));
        }
        if (!roleProperty.allowedValues().isEmpty() || roleProperty.prefillJson() != null) {
            problems.add(new Problem(at, "allowed values and pre-fills are set on a property, not a group"));
        }
    }

    private void checkValues(Kind kind, RoleProperty roleProperty, AdminPropertyDefinitionView property, String at, List<Problem> problems) {
        if (kind == Kind.VIEWER && !roleProperty.allowedValues().isEmpty()) {
            problems.add(new Problem(at + PATH_ALLOWED_VALUES, "a viewer role doesn't set values"));
        }
        if (kind != Kind.CREATOR && roleProperty.prefillJson() != null) {
            problems.add(new Problem(at + ".prefill", "only creator roles pre-fill values"));
        }
        Set<String> listKeys = roleProperty.allowedValues().isEmpty() ? null : checkAllowedValues(roleProperty, property, at, problems);
        if (roleProperty.prefillJson() != null) {
            checkPrefill(roleProperty, property, listKeys, at + ".prefill", problems);
        }
    }

    /** Each allowed value is in the property's controlled list; returns the list's keys (null: it has no list). */
    private Set<String> checkAllowedValues(RoleProperty roleProperty, AdminPropertyDefinitionView property, String at, List<Problem> problems) {
        if (property.controlledListId() == null) {
            problems.add(new Problem(at + PATH_ALLOWED_VALUES, "allowed values apply only to controlled-list properties"));
            return null;
        }
        Set<String> listKeys = listKeys(property);
        for (String value : roleProperty.allowedValues()) {
            if (!listKeys.contains(ControlledListValues.key(property.type(), value))) {
                problems.add(new Problem(at + PATH_ALLOWED_VALUES, "'" + value + "' isn't in the property's list"));
            }
        }
        return listKeys;
    }

    private void checkPrefill(RoleProperty roleProperty, AdminPropertyDefinitionView property, Set<String> listKeys, String at,
                              List<Problem> problems) {
        JsonNode prefill;
        try {
            prefill = JSON.readTree(roleProperty.prefillJson());
        } catch (JacksonException _) {
            problems.add(new Problem(at, "not valid JSON"));
            return;
        }
        // One value for a single-value property; a list of them for a set or list.
        boolean many = property.cardinality() != PropertyCardinality.SINGLE;
        if (many != prefill.isArray()) {
            problems.add(new Problem(at, many ? "a pre-fill for several values is a list" : "a pre-fill for one value isn't a list"));
            return;
        }
        if (property.controlledListId() == null) return;
        Set<String> keys = listKeys != null ? listKeys : listKeys(property);
        for (JsonNode value : many ? prefill.values() : List.of(prefill)) {
            if (!value.isValueNode()) continue;
            String key = ControlledListValues.key(property.type(), value.asString());
            if (!keys.contains(key)) {
                problems.add(new Problem(at, "the pre-fill isn't in the property's list"));
            } else if (!roleProperty.allowedValues().isEmpty() && roleProperty.allowedValues().stream()
                    .noneMatch(v -> ControlledListValues.key(property.type(), v).equals(key))) {
                problems.add(new Problem(at, "the pre-fill isn't one of the allowed values"));
            }
        }
    }

    private Set<String> listKeys(AdminPropertyDefinitionView property) {
        return controlledListService.getValues(property.controlledListId(), property.type()).stream()
                .map(AllowedControlledListValue::value)
                .map(v -> ControlledListValues.key(property.type(), v))
                .collect(Collectors.toSet());
    }

    // --- Link lists ---

    private void checkLinks(Role role, AdminItemDefinitionView type, Context context, List<Problem> problems) {
        Map<UUID, AdminItemLinkPerspectiveView> perspectives = new HashMap<>();
        if (type.links() != null) type.links().values().forEach(list -> list.forEach(p -> perspectives.put(p.id(), p)));
        Set<UUID> seen = new HashSet<>();
        for (int i = 0; i < role.links().size(); i++) {
            RoleLink link = role.links().get(i);
            String at = "links[" + i + "]";
            if (!seen.add(link.perspectiveId())) problems.add(new Problem(at, INCLUDED_TWICE));
            AdminItemLinkPerspectiveView perspective = perspectives.get(link.perspectiveId());
            if (perspective == null) {
                problems.add(new Problem(at, "no such link list on this item type"));
                continue;
            }
            checkLinkForKind(role.kind(), link, at, problems);
            checkCategories(link.farCategoryIds(), context.farScopes(perspective), context, at + ".farCategories", problems);
            AdminLinkView linkType = context.links().get(perspective.linkId());
            Contents linkContents = linkType == null ? new Contents(Map.of(), Set.of()) : contents(linkType.properties(), linkType.groups());
            checkProperties(role.kind(), link.properties(), linkContents, at + PATH_PROPERTIES, problems);
            checkProperties(role.kind(), link.addProperties(), linkContents, at + PATH_ADD_PROPERTIES, problems);
        }
    }

    /** What one included link list or binary link grants, and what to call it in problems. */
    private record LinkGrants(boolean canAdd, boolean canEdit, boolean canRemove, List<RoleProperty> properties,
                              List<RoleProperty> addProperties, String links, String list, String linkProperty,
                              String linkProperties) {
        static LinkGrants of(RoleLink link) {
            return new LinkGrants(link.canAdd(), link.canEdit(), link.canRemove(), link.properties(), link.addProperties(),
                    "links", "link list", "link property", "link properties");
        }

        static LinkGrants of(RoleBinaryLink link) {
            return new LinkGrants(link.canAdd(), link.canEdit(), link.canRemove(), link.properties(), link.addProperties(),
                    "binary links", "binary link", "binary link property", "binary link properties");
        }
    }

    /** What a link list may do for the role's kind: only an editor's adds, edits or removes links. */
    private static void checkLinkForKind(Kind kind, RoleLink link, String at, List<Problem> problems) {
        checkForKind(kind, LinkGrants.of(link), at, problems);
        if (kind == Kind.VIEWER && !link.farCategoryIds().isEmpty()) {
            problems.add(new Problem(at + ".farCategories", "a viewer role sees links to whatever its holders can see"));
        }
    }

    private static void checkForKind(Kind kind, LinkGrants link, String at, List<Problem> problems) {
        if (kind == Kind.EDITOR) {
            checkEditorLink(link, at, problems);
            return;
        }
        if (link.canAdd() || link.canEdit() || link.canRemove()) {
            problems.add(new Problem(at, "only editor roles add, edit or remove " + link.links()));
        }
        if (!link.addProperties().isEmpty()) {
            problems.add(new Problem(at + PATH_ADD_PROPERTIES, "only editor roles add " + link.links() + ", with or without properties"));
        }
    }

    /**
     * An editor's link list grants something, and each set of link properties goes with its switch: those it edits with
     * Edit (which then needs some), those it sets when adding with Add.
     */
    private static void checkEditorLink(LinkGrants link, String at, List<Problem> problems) {
        if (!link.canAdd() && !link.canEdit() && !link.canRemove()) {
            problems.add(new Problem(at, "an editor role's " + link.list() + " adds, edits or removes " + link.links()));
        }
        if (link.canEdit() && link.properties().isEmpty()) {
            problems.add(new Problem(at + PATH_PROPERTIES, "editing " + link.links() + " needs at least one " + link.linkProperty() + " to change"));
        }
        if (!link.canEdit() && !link.properties().isEmpty()) {
            problems.add(new Problem(at + PATH_PROPERTIES, link.linkProperties() + " to change need editing " + link.links() + " on"));
        }
        if (!link.canAdd() && !link.addProperties().isEmpty()) {
            problems.add(new Problem(at + PATH_ADD_PROPERTIES, link.linkProperties() + " to set when adding need adding " + link.links() + " on"));
        }
    }

    // --- Binary links ---

    private void checkBinaryLinks(Role role, AdminItemDefinitionView type, Context context, List<Problem> problems) {
        Map<UUID, AdminBinaryLinkPerspectiveView> perspectives = new HashMap<>();
        type.binaryLinks().values().forEach(p -> perspectives.put(p.id(), p));
        Set<UUID> seen = new HashSet<>();
        for (int i = 0; i < role.binaryLinks().size(); i++) {
            RoleBinaryLink link = role.binaryLinks().get(i);
            String at = "binaryLinks[" + i + "]";
            if (!seen.add(link.perspectiveId())) problems.add(new Problem(at, INCLUDED_TWICE));
            AdminBinaryLinkPerspectiveView perspective = perspectives.get(link.perspectiveId());
            if (perspective == null) {
                problems.add(new Problem(at, "no such binary link on this item type"));
                continue;
            }
            checkForKind(role.kind(), LinkGrants.of(link), at, problems);
            AdminBinaryLinkView linkType = context.binaryLinks().get(perspective.linkId());
            Contents linkContents = linkType == null ? new Contents(Map.of(), Set.of()) : contents(linkType.properties(), linkType.groups());
            checkProperties(role.kind(), link.properties(), linkContents, at + PATH_PROPERTIES, problems);
            checkProperties(role.kind(), link.addProperties(), linkContents, at + PATH_ADD_PROPERTIES, problems);
        }
    }

    // --- Transitions and state machines ---

    private static void checkStateMachines(Role role, AdminItemDefinitionView type, List<Problem> problems) {
        List<AdminStateMachineView> machines = type.stateMachines() == null ? List.of() : type.stateMachines();
        Set<UUID> machineIds = machines.stream().map(AdminStateMachineView::id).collect(Collectors.toSet());
        Set<UUID> transitionIds = machines.stream().flatMap(m -> m.states().stream())
                .flatMap(s -> s.transitions().stream()).map(t -> t.id()).collect(Collectors.toSet());
        for (UUID id : role.transitionIds()) {
            if (!transitionIds.contains(id)) problems.add(new Problem(PATH_TRANSITIONS, "no such transition on this item type: " + id));
        }
        for (UUID id : role.stateMachineStartIds()) {
            if (!machineIds.contains(id)) problems.add(new Problem("stateMachineStarts", "no such state machine on this item type: " + id));
        }
    }

    // --- The schema and categories, indexed once per check ---

    private record Context(Map<UUID, AdminItemDefinitionView> items, Map<String, AdminItemDefinitionView> itemsByName,
                           Map<String, AdminTraitDefinitionView> traitsByName, Map<UUID, AdminLinkView> links,
                           Map<UUID, AdminBinaryLinkView> binaryLinks, Map<UUID, CategoryRecord> categories) {

        Context(AdminSchemaView schema, List<CategoryRecord> categories) {
            this(schema.items().stream().collect(Collectors.toMap(AdminItemDefinitionView::id, i -> i)),
                    schema.items().stream().collect(Collectors.toMap(AdminItemDefinitionView::name, i -> i, (a, _) -> a)),
                    schema.traits().stream().collect(Collectors.toMap(AdminTraitDefinitionView::name, t -> t, (a, _) -> a)),
                    schema.links().stream().collect(Collectors.toMap(AdminLinkView::id, l -> l)),
                    schema.binaryLinks().stream().collect(Collectors.toMap(AdminBinaryLinkView::id, l -> l)),
                    categories.stream().collect(Collectors.toMap(CategoryRecord::id, m -> m)));
        }

        /** The scopes a category of this type may have: the type, its supertypes, and its traits. */
        Set<UUID> categoryScopes(AdminItemDefinitionView type) {
            Set<UUID> scopes = new HashSet<>();
            AdminItemDefinitionView current = type;
            while (current != null && scopes.add(current.id())) {
                current.traits().forEach(t -> scopes.add(t.id()));
                current = current.supertypeId() == null ? null : items.get(current.supertypeId());
            }
            return scopes;
        }

        /** The scopes a far item's category may have: those of each target type, or of a target trait and its implementers. */
        Set<UUID> farScopes(AdminItemLinkPerspectiveView perspective) {
            Set<UUID> scopes = new HashSet<>();
            for (TargetEntityView target : perspective.targets()) {
                AdminItemDefinitionView item = itemsByName.get(target.name());
                if ("item".equals(target.kind()) && item != null) {
                    scopes.addAll(categoryScopes(item));
                } else if (traitsByName.containsKey(target.name())) {
                    UUID traitId = traitsByName.get(target.name()).id();
                    scopes.add(traitId);
                    items.values().stream().filter(i -> i.traits().stream().anyMatch(t -> t.id().equals(traitId)))
                            .forEach(i -> scopes.addAll(categoryScopes(i)));
                }
            }
            return scopes;
        }
    }
}

/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package org.ntrloc.graph.configuration.access.grant;

import org.ntrloc.graph.configuration.access.category.CategoryStoreReader;
import org.ntrloc.graph.configuration.schema.type.SchemaService;
import org.ntrloc.graph.configuration.schema.view.admin.AdminItemDefinitionView;
import org.ntrloc.graph.configuration.schema.view.admin.AdminLinkView;
import org.ntrloc.graph.configuration.schema.view.admin.AdminPropertyDefinitionView;
import org.ntrloc.graph.configuration.schema.view.admin.AdminPropertyGroupView;
import org.ntrloc.graph.security.identity.user.UserStore;
import org.ntrloc.graph.configuration.access.group.UserGroupStore;
import org.ntrloc.graph.security.identity.principal.NtrlocPrincipal;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;
import org.springframework.web.server.ResponseStatusException;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * What the grants API says, wherever it is served: live (GrantsAdminController) or in a changeset
 * (ChangesetGrantsAdminController). The shapes, the principal syntax ("user:{id}", "group:{id}"), and the reads, given
 * the grants to read. Read-only: grants are compiled from roles.
 */
@Component
public class GrantsApi {

    /**
     * A principal: a user or a group.
     *
     * @param kind principal kind: user or group
     * @param id its id
     */
    public record PrincipalRef(String kind, UUID id) {}

    /**
     * A principal's own permissions.
     *
     * @param principal the principal
     * @param permissions its permissions
     */
    public record PrincipalPermissions(PrincipalRef principal, List<Permission> permissions) {}


    /**
     * What there is to grant against.
     *
     * @param id its id
     * @param name its name
     */
    public record Named(UUID id, String name) {}

    /**
     * A perspective, with its link properties.
     *
     * @param id its id
     * @param name its name
     * @param properties property access, by property id
     */
    public record PerspectiveTarget(UUID id, String name, List<Named> properties) {}

    /**
     * A transition, between its states.
     *
     * @param id its id
     * @param name its name
     * @param fromStateName the state it leaves
     * @param toStateName the state it enters
     */
    public record TransitionTarget(UUID id, String name, String fromStateName, String toStateName) {}

    /**
     * A state machine, with its transitions.
     *
     * @param id its id
     * @param name its name
     * @param transitions its transitions
     */
    public record StateMachineTarget(UUID id, String name, List<TransitionTarget> transitions) {}

    /**
     * An item type, with what in it can be granted.
     *
     * @param id its id
     * @param name its name
     * @param properties property access, by property id
     * @param perspectives its perspectives
     * @param stateMachines its state machines
     */
    public record ItemTypeTarget(UUID id, String name, List<Named> properties, List<PerspectiveTarget> perspectives,
                                 List<StateMachineTarget> stateMachines) {}

    /**
     * A category.
     *
     * @param id its id
     * @param name its name
     * @param description its description
     * @param scopeKind what it scopes
     * @param scopeId the item type or trait it scopes
     */
    public record CategoryTarget(UUID id, String name, String description, String scopeKind, UUID scopeId) {}

    /**
     * What there is to grant against.
     *
     * @param itemTypes the item types
     * @param categories the categories
     */
    public record GrantTargets(List<ItemTypeTarget> itemTypes, List<CategoryTarget> categories) {}

    private final CategoryStoreReader categoryReader;
    private final SchemaService schemaService;
    private final UserStore userStore;
    private final UserGroupStore userGroupStore;

    /**
     * Creates the API.
     *
     * @param categoryReader reads categories
     * @param schemaService reads the schema
     * @param userStore checks users
     * @param userGroupStore checks groups
     */
    public GrantsApi(CategoryStoreReader categoryReader, SchemaService schemaService, UserStore userStore, UserGroupStore userGroupStore) {
        this.categoryReader = categoryReader;
        this.schemaService = schemaService;
        this.userStore = userStore;
        this.userGroupStore = userGroupStore;
    }

    /**
     * Each named principal's own permissions, in the order asked for.
     *
     * @param grants the grants
     * @param principals the principals, as "user:{id}" or "group:{id}"
     * @return the permissions
     */
    public List<PrincipalPermissions> permissions(GrantsView grants, List<String> principals) {
        return permissions(grants, principals, this::exists);
    }

    /**
     * As above, with {@code exists} saying which principals there are (a draft has groups live doesn't).
     *
     * @param grants the grants
     * @param principals the principals, as "user:{id}" or "group:{id}"
     * @param exists which principals there are
     * @return the permissions
     */
    public List<PrincipalPermissions> permissions(GrantsView grants, List<String> principals, java.util.function.Predicate<PrincipalRef> exists) {
        return principals.stream().map(GrantsApi::parsePrincipal).map(principal -> {
            requireExists(principal, exists);
            return new PrincipalPermissions(principal, grants.permissionsOf(principalType(principal), principal.id()).stream()
                    .sorted(Comparator.comparing(Permission::toString)).toList());
        }).toList();
    }

    /**
     * What there is to grant against.
     *
     * @return the targets
     */
    public GrantTargets targets() {
        var schema = schemaService.getAdminSchema();
        Map<UUID, AdminLinkView> linksById = schema.links().stream().collect(Collectors.toMap(AdminLinkView::id, Function.identity()));
        var itemTypes = schema.items().stream()
                .filter(item -> !item.abstractType())
                .map(item -> itemTypeTarget(item, linksById))
                .sorted(Comparator.comparing(ItemTypeTarget::name, String.CASE_INSENSITIVE_ORDER))
                .toList();
        var categories = categoryReader.getAllCategories().stream()
                .map(m -> new CategoryTarget(m.id(), m.name(), m.description(), m.scopeKind(), m.scopeId()))
                .sorted(Comparator.comparing(CategoryTarget::name, String.CASE_INSENSITIVE_ORDER))
                .toList();
        return new GrantTargets(itemTypes, categories);
    }

    /**
     * Refuses anyone but an admin.
     *
     * @param user the user
     */
    public static void requireAdmin(NtrlocPrincipal user) {
        if (!user.isAdmin()) throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Only admins can manage grants");
    }

    private static ItemTypeTarget itemTypeTarget(AdminItemDefinitionView item, Map<UUID, AdminLinkView> linksById) {
        List<PerspectiveTarget> perspectives = new ArrayList<>();
        if (item.links() != null) {
            item.links().forEach((name, views) -> views.forEach(view -> {
                var link = linksById.get(view.linkId());
                perspectives.add(new PerspectiveTarget(view.id(), name, link == null ? List.of() : properties(link.properties(), link.groups())));
            }));
        }
        perspectives.sort(Comparator.comparing(PerspectiveTarget::name, String.CASE_INSENSITIVE_ORDER));
        List<StateMachineTarget> stateMachines = item.stateMachines() == null ? List.of() : item.stateMachines().stream()
                .map(sm -> new StateMachineTarget(sm.id(), sm.name(), sm.states().stream()
                        .filter(state -> !"START".equals(state.kind()))
                        .flatMap(state -> state.transitions().stream()
                                .map(t -> new TransitionTarget(t.id(), t.name(), state.name(), t.toStateName())))
                        .toList()))
                .toList();
        return new ItemTypeTarget(item.id(), item.name(), properties(item.properties(), item.groups()), perspectives, stateMachines);
    }

    /** Grantable properties are leaves; a property inside a group is named by its path ("address.city"). */
    private static List<Named> properties(List<AdminPropertyDefinitionView> properties, List<AdminPropertyGroupView> groups) {
        List<Named> out = new ArrayList<>();
        collectProperties("", properties, groups, out);
        return out;
    }

    private static void collectProperties(String prefix, List<AdminPropertyDefinitionView> properties, List<AdminPropertyGroupView> groups, List<Named> out) {
        if (properties != null) properties.forEach(p -> out.add(new Named(p.id(), prefix + p.name())));
        if (groups != null) groups.forEach(g -> collectProperties(prefix + g.name() + ".", g.properties(), g.groups(), out));
    }

    /**
     * A principal from its text form.
     *
     * @param value the principal, as "user:{id}" or "group:{id}"
     * @return the principal
     */
    public static PrincipalRef parsePrincipal(String value) {
        int colon = value.indexOf(':');
        try {
            if (colon > 0) {
                var principal = new PrincipalRef(value.substring(0, colon), UUID.fromString(value.substring(colon + 1)));
                principalType(principal);
                return principal;
            }
        } catch (IllegalArgumentException | ResponseStatusException e) {
            // fall through to the one error message below
        }
        throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "principal is user:{id} or group:{id}, not " + value);
    }

    /**
     * A principal's type, as grant rows name it.
     *
     * @param principal the principal
     * @return USER or USER_GROUP
     */
    public static String principalType(PrincipalRef principal) {
        return switch (principal.kind() == null ? "" : principal.kind()) {
            case "user" -> "USER";
            case "group" -> "USER_GROUP";
            default -> throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "principal kind is user or group");
        };
    }

    /**
     * Refuses a principal that does not exist.
     *
     * @param principal the principal
     */
    public void requireExists(PrincipalRef principal) {
        requireExists(principal, this::exists);
    }

    private static void requireExists(PrincipalRef principal, java.util.function.Predicate<PrincipalRef> exists) {
        if (!exists.test(principal)) throw new ResponseStatusException(HttpStatus.NOT_FOUND, "No such " + principal.kind());
    }

    /**
     * Whether a user exists.
     *
     * @param userId the user
     * @return whether one does
     */
    public boolean isUser(UUID userId) {
        return userStore.findUserById(userId).isPresent();
    }

    private boolean exists(PrincipalRef principal) {
        return "user".equals(principal.kind())
                ? userStore.findUserById(principal.id()).isPresent()
                : userGroupStore.findUserGroupById(principal.id()).isPresent();
    }

}

package org.ntrloc.graph.db.partition.authorization;

import org.ntrloc.graph.db.partition.authorization.repository.GrantsView;
import org.ntrloc.graph.db.partition.authorization.repository.CategoryStoreReader;
import org.ntrloc.graph.db.partition.authorization.repository.Permission;
import org.ntrloc.graph.db.partition.schema.SchemaService;
import org.ntrloc.graph.db.partition.schema.definition.view.admin.AdminItemDefinitionView;
import org.ntrloc.graph.db.partition.schema.definition.view.admin.AdminLinkView;
import org.ntrloc.graph.db.partition.schema.definition.view.admin.AdminPropertyDefinitionView;
import org.ntrloc.graph.db.partition.schema.definition.view.admin.AdminPropertyGroupView;
import org.ntrloc.graph.db.partition.security.repository.UserStore;
import org.ntrloc.graph.db.partition.security.repository.UserGroupStore;
import org.ntrloc.graph.principal.NtrlocPrincipal;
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

// What the grants API says, whichever address it's served at: live (GrantsAdminController) or in a draft
// (DraftGrantsAdminController). The shapes, the principal syntax ("user:{id}", "group:{id}"), and the
// reads, given the grants to read. Read-only: grants are compiled from roles (docs/ntrloc-roles-plan.md A.4).
@Component
public class GrantsApi {

    public record PrincipalRef(String kind, UUID id) {}

    public record PrincipalPermissions(PrincipalRef principal, List<Permission> permissions) {}


    // What there is to grant against.
    public record Named(UUID id, String name) {}

    public record PerspectiveTarget(UUID id, String name, List<Named> properties) {}

    public record TransitionTarget(UUID id, String name, String fromStateName, String toStateName) {}

    public record StateMachineTarget(UUID id, String name, List<TransitionTarget> transitions) {}

    public record ItemTypeTarget(UUID id, String name, List<Named> properties, List<PerspectiveTarget> perspectives,
                                 List<StateMachineTarget> stateMachines) {}

    public record CategoryTarget(UUID id, String name, String description, String scopeKind, UUID scopeId) {}

    public record GrantTargets(List<ItemTypeTarget> itemTypes, List<CategoryTarget> categories) {}

    private final CategoryStoreReader categoryReader;
    private final SchemaService schemaService;
    private final UserStore userStore;
    private final UserGroupStore userGroupStore;

    public GrantsApi(CategoryStoreReader categoryReader, SchemaService schemaService, UserStore userStore, UserGroupStore userGroupStore) {
        this.categoryReader = categoryReader;
        this.schemaService = schemaService;
        this.userStore = userStore;
        this.userGroupStore = userGroupStore;
    }

    /** Each named principal's own permissions, in the order asked for. */
    public List<PrincipalPermissions> permissions(GrantsView grants, List<String> principals) {
        return permissions(grants, principals, this::exists);
    }

    /** As above, with `exists` saying which principals there are (a draft has groups live doesn't). */
    public List<PrincipalPermissions> permissions(GrantsView grants, List<String> principals, java.util.function.Predicate<PrincipalRef> exists) {
        return principals.stream().map(GrantsApi::parsePrincipal).map(principal -> {
            requireExists(principal, exists);
            return new PrincipalPermissions(principal, grants.permissionsOf(principalType(principal), principal.id()).stream()
                    .sorted(Comparator.comparing(Permission::toString)).toList());
        }).toList();
    }

    /** What there is to grant against. */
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

    // Grantable properties are leaves; a property inside a group is named by its path ("address.city").
    private static List<Named> properties(List<AdminPropertyDefinitionView> properties, List<AdminPropertyGroupView> groups) {
        List<Named> out = new ArrayList<>();
        collectProperties("", properties, groups, out);
        return out;
    }

    private static void collectProperties(String prefix, List<AdminPropertyDefinitionView> properties, List<AdminPropertyGroupView> groups, List<Named> out) {
        if (properties != null) properties.forEach(p -> out.add(new Named(p.id(), prefix + p.name())));
        if (groups != null) groups.forEach(g -> collectProperties(prefix + g.name() + ".", g.properties(), g.groups(), out));
    }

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

    public static String principalType(PrincipalRef principal) {
        return switch (principal.kind() == null ? "" : principal.kind()) {
            case "user" -> "USER";
            case "group" -> "USER_GROUP";
            default -> throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "principal kind is user or group");
        };
    }

    public void requireExists(PrincipalRef principal) {
        requireExists(principal, this::exists);
    }

    private static void requireExists(PrincipalRef principal, java.util.function.Predicate<PrincipalRef> exists) {
        if (!exists.test(principal)) throw new ResponseStatusException(HttpStatus.NOT_FOUND, "No such " + principal.kind());
    }

    public boolean isUser(UUID userId) {
        return userStore.findUserById(userId).isPresent();
    }

    private boolean exists(PrincipalRef principal) {
        return "user".equals(principal.kind())
                ? userStore.findUserById(principal.id()).isPresent()
                : userGroupStore.findUserGroupById(principal.id()).isPresent();
    }

}

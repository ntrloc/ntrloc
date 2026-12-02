package org.ntrloc.graph.db.partition.authorization;

import org.ntrloc.graph.db.partition.authorization.RoleValidator.InvalidRoleException;
import org.ntrloc.graph.db.partition.authorization.RoleValidator.Problem;
import org.ntrloc.graph.db.partition.authorization.repository.Role;
import org.ntrloc.graph.db.partition.authorization.repository.Role.Kind;
import org.ntrloc.graph.db.partition.authorization.repository.Role.RoleLink;
import org.ntrloc.graph.db.partition.authorization.repository.Role.RoleProperty;
import org.ntrloc.graph.db.partition.security.repository.UserGroupStore;
import org.ntrloc.graph.db.partition.security.repository.UserStore;
import org.ntrloc.graph.principal.ExternalPrincipalResolver;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.UUID;

/**
 * Roles over HTTP (docs/ntrloc-roles-plan.md C.1), admins only: list, read, create, replace and delete roles,
 * assign and unassign them, and list the roles a user or group holds. A role that can't be saved comes back
 * as 400 with every problem and where it is; a name already used for the type, as 409.
 */
@RestController
@RequestMapping("/api/admin/roles")
public class RoleAdminController {

    // Flags are Boolean, not boolean: absent means false (Jackson refuses a missing primitive).
    public record PropertyBody(UUID propertyId, UUID propertyGroupId, Set<String> allowedValues, JsonNode prefill) {}

    public record LinkBody(UUID perspectiveId, Boolean canAdd, Boolean canEdit, Boolean canRemove, Set<UUID> farCategoryIds,
                           List<PropertyBody> properties, List<PropertyBody> addProperties) {}

    public record RoleBody(UUID itemTypeId, String name, String description, Kind kind, Boolean canDelete, Set<UUID> categoryIds,
                           List<PropertyBody> properties, List<LinkBody> links, Set<UUID> transitionIds, Set<UUID> stateMachineStartIds) {}

    public record AssignmentView(String principalType, UUID principalId) {}

    public record RoleView(UUID id, UUID itemTypeId, String name, String description, Kind kind, boolean canDelete,
                           Set<UUID> categoryIds, List<PropertyBody> properties, List<LinkBody> links, Set<UUID> transitionIds,
                           Set<UUID> stateMachineStartIds, List<AssignmentView> assignments) {}

    /** A role a principal holds: directly ({@code via} is the principal itself) or through a group. */
    public record HeldRoleView(UUID roleId, String name, UUID itemTypeId, Kind kind, AssignmentView via) {}

    public record ProblemsView(List<Problem> problems) {}

    private static final JsonMapper JSON = JsonMapper.builder().build();
    private static final Set<String> PRINCIPAL_TYPES = Set.of("USER", "USER_GROUP");
    private static final String ROLE_NAME_CONSTRAINT = "authorization_role_item_type_id_name_key";

    private final RoleService roleService;
    private final UserStore userStore;
    private final UserGroupStore userGroupStore;
    private final ExternalPrincipalResolver principalResolver;
    private final RoleWarnings roleWarnings;

    public RoleAdminController(RoleService roleService, UserStore userStore, UserGroupStore userGroupStore,
                               ExternalPrincipalResolver principalResolver, RoleWarnings roleWarnings) {
        this.roleWarnings = roleWarnings;
        this.roleService = roleService;
        this.userStore = userStore;
        this.userGroupStore = userGroupStore;
        this.principalResolver = principalResolver;
    }

    @GetMapping
    List<RoleView> listRoles(@RequestParam(required = false) UUID itemTypeId, Authentication authentication) {
        requireAdmin(authentication);
        List<Role> roles = itemTypeId == null ? roleService.getAllRoles() : roleService.getRolesForItemType(itemTypeId);
        return roles.stream().map(this::view).toList();
    }

    @GetMapping("/{id}")
    RoleView getRole(@PathVariable UUID id, Authentication authentication) {
        requireAdmin(authentication);
        return view(roleService.getRole(id).orElseThrow(() -> notFound("role")));
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    RoleView createRole(@RequestBody RoleBody body, Authentication authentication) {
        requireAdmin(authentication);
        return view(roleService.createRole(role(null, body)));
    }

    @PutMapping("/{id}")
    RoleView replaceRole(@PathVariable UUID id, @RequestBody RoleBody body, Authentication authentication) {
        requireAdmin(authentication);
        return view(roleService.updateRole(role(id, body)).orElseThrow(() -> notFound("role")));
    }

    @DeleteMapping("/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void deleteRole(@PathVariable UUID id, Authentication authentication) {
        requireAdmin(authentication);
        if (!roleService.deleteRole(id)) throw notFound("role");
    }

    @PutMapping("/{id}/assignments/{principalType}/{principalId}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void assign(@PathVariable UUID id, @PathVariable String principalType, @PathVariable UUID principalId, Authentication authentication) {
        requireAdmin(authentication);
        roleService.getRole(id).orElseThrow(() -> notFound("role"));
        requirePrincipal(principalType, principalId);
        roleService.assign(id, principalType, principalId);
    }

    @DeleteMapping("/{id}/assignments/{principalType}/{principalId}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void unassign(@PathVariable UUID id, @PathVariable String principalType, @PathVariable UUID principalId, Authentication authentication) {
        requireAdmin(authentication);
        if (!roleService.unassign(id, principalType, principalId)) throw notFound("assignment");
    }

    /** What the role lets its holders reach but not see, per assignment (docs/ntrloc-roles-plan.md D.2, D.3). */
    @GetMapping("/{id}/warnings")
    List<RoleWarnings.Warning> warnings(@PathVariable UUID id, Authentication authentication) {
        requireAdmin(authentication);
        return roleWarnings.forRole(roleService.getRole(id).orElseThrow(() -> notFound("role")));
    }

    /** What of an item type no viewer or editor role shows anyone (docs/ntrloc-roles-plan.md D.1). */
    @GetMapping("/unseen")
    List<RoleWarnings.Unseen> unseen(@RequestParam UUID itemTypeId, Authentication authentication) {
        requireAdmin(authentication);
        return roleWarnings.unseen(itemTypeId);
    }

    /** The roles a user holds directly and through their groups (and the groups above them), or a group holds. */
    @GetMapping("/held")
    List<HeldRoleView> heldRoles(@RequestParam String principalType, @RequestParam UUID principalId, Authentication authentication) {
        requireAdmin(authentication);
        requirePrincipal(principalType, principalId);
        List<AssignmentView> holders = new ArrayList<>(List.of(new AssignmentView(principalType, principalId)));
        Set<UUID> groups = "USER".equals(principalType) ? userGroupStore.getUserGroupIdsForUser(principalId)
                : Set.copyOf(userGroupStore.ancestorsOf(principalId));
        groups.stream().filter(g -> !g.equals(principalId)).forEach(g -> holders.add(new AssignmentView("USER_GROUP", g)));

        List<HeldRoleView> held = new ArrayList<>();
        for (Role role : roleService.getAllRoles()) {
            for (Role.Assignment a : roleService.getAssignments(role.id())) {
                AssignmentView holder = new AssignmentView(a.principalType(), a.principalId());
                if (holders.contains(holder)) held.add(new HeldRoleView(role.id(), role.name(), role.itemTypeId(), role.kind(), holder));
            }
        }
        return held;
    }

    @ExceptionHandler(InvalidRoleException.class)
    ResponseEntity<ProblemsView> invalidRole(InvalidRoleException e) {
        return ResponseEntity.badRequest().body(new ProblemsView(e.problems()));
    }

    // Only the role-name constraint is a name clash; any other duplicate is a fault, not the caller's.
    @ExceptionHandler(DuplicateKeyException.class)
    ResponseEntity<ProblemsView> duplicateName(DuplicateKeyException e) {
        if (e.getMessage() == null || !e.getMessage().contains(ROLE_NAME_CONSTRAINT)) throw e;
        return ResponseEntity.status(HttpStatus.CONFLICT)
                .body(new ProblemsView(List.of(new Problem("name", "this item type already has a role with that name"))));
    }

    // --- Translation between the API's shape and the role's ---

    private static Role role(UUID id, RoleBody body) {
        if (body.kind() == null) throw new IllegalArgumentException("kind is required");
        return new Role(id, body.itemTypeId(), body.name(), body.description(), body.kind(), Boolean.TRUE.equals(body.canDelete()),
                orEmpty(body.categoryIds()), roleProperties(body.properties()),
                orEmpty(body.links()).stream().map(l -> new RoleLink(l.perspectiveId(), Boolean.TRUE.equals(l.canAdd()),
                        Boolean.TRUE.equals(l.canEdit()), Boolean.TRUE.equals(l.canRemove()), orEmpty(l.farCategoryIds()),
                        roleProperties(l.properties()), roleProperties(l.addProperties()))).toList(),
                orEmpty(body.transitionIds()), orEmpty(body.stateMachineStartIds()));
    }

    private static List<RoleProperty> roleProperties(List<PropertyBody> bodies) {
        return orEmpty(bodies).stream().map(p -> {
            if ((p.propertyId() == null) == (p.propertyGroupId() == null)) {
                throw new IllegalArgumentException("each property needs exactly one of propertyId and propertyGroupId");
            }
            String prefill = p.prefill() == null || p.prefill().isNull() ? null : JSON.writeValueAsString(p.prefill());
            return new RoleProperty(p.propertyId(), p.propertyGroupId(), orEmpty(p.allowedValues()), prefill);
        }).toList();
    }

    private RoleView view(Role role) {
        return new RoleView(role.id(), role.itemTypeId(), role.name(), role.description(), role.kind(), role.canDelete(),
                role.categoryIds(), bodies(role.properties()),
                role.links().stream().map(l -> new LinkBody(l.perspectiveId(), l.canAdd(), l.canEdit(), l.canRemove(),
                        l.farCategoryIds(), bodies(l.properties()), bodies(l.addProperties()))).toList(),
                role.transitionIds(), role.stateMachineStartIds(),
                roleService.getAssignments(role.id()).stream().map(a -> new AssignmentView(a.principalType(), a.principalId())).toList());
    }

    private static List<PropertyBody> bodies(List<RoleProperty> roleProperties) {
        return roleProperties.stream().map(c -> new PropertyBody(c.propertyId(), c.propertyGroupId(), c.allowedValues(),
                c.prefillJson() == null ? null : JSON.readTree(c.prefillJson()))).toList();
    }

    private static <T> List<T> orEmpty(List<T> list) {
        return list == null ? List.of() : list;
    }

    private static <T> Set<T> orEmpty(Set<T> set) {
        return set == null ? Set.of() : set;
    }

    private void requirePrincipal(String principalType, UUID principalId) {
        if (!PRINCIPAL_TYPES.contains(principalType)) throw new IllegalArgumentException("principalType must be USER or USER_GROUP");
        boolean exists = "USER".equals(principalType) ? userStore.findUserById(principalId).isPresent()
                : userGroupStore.findUserGroupById(principalId).isPresent();
        if (!exists) throw notFound(principalType.equals("USER") ? "user" : "group");
    }

    private static ResponseStatusException notFound(String what) {
        return new ResponseStatusException(HttpStatus.NOT_FOUND, "no such " + what);
    }

    private void requireAdmin(Authentication authentication) {
        if (!principalResolver.resolve(authentication).isAdmin()) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Only admins can manage roles");
        }
    }
}

/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package org.ntrloc.graph.configuration.access.role;

import org.ntrloc.graph.configuration.access.role.RoleValidator.Problem;
import org.ntrloc.graph.configuration.access.role.Role.Kind;
import org.ntrloc.graph.configuration.access.group.UserGroupStore;
import org.ntrloc.graph.security.identity.user.UserStore;
import org.ntrloc.graph.security.identity.principal.ExternalPrincipalResolver;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;
import tools.jackson.databind.JsonNode;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.UUID;

/**
 * Live's roles over HTTP (docs/ntrloc-roles-plan.md C.1), admins only: list and read roles, what they let holders
 * reach but not see, and the roles a user or group holds. Roles change only through a changeset
 * (/api/changesets/{id}/roles, docs/ntrloc-changesets-plan.md step 1.3), in the same shapes.
 */
@RestController
@RequestMapping("/api/admin/roles")
public class RoleAdminController {

    // Flags are Boolean, not boolean: absent means false (Jackson refuses a missing primitive).
    public record PropertyBody(UUID propertyId, UUID propertyGroupId, Set<String> allowedValues, JsonNode prefill) {}

    public record LinkBody(UUID perspectiveId, Boolean canAdd, Boolean canEdit, Boolean canRemove, Set<UUID> farCategoryIds,
                           List<PropertyBody> properties, List<PropertyBody> addProperties) {}

    /** A binary link (its item end's perspective) the role includes; as a LinkBody, without far categories. */
    public record BinaryLinkBody(UUID perspectiveId, Boolean canAdd, Boolean canEdit, Boolean canRemove,
                                 List<PropertyBody> properties, List<PropertyBody> addProperties) {}

    /**
     * A role as saved, whole: in a changeset, with who holds it ({@code assignments}) and the version it was read at
     * ({@code version}, from RoleView; none for a new role).
     */
    public record RoleBody(UUID itemTypeId, String name, String description, Kind kind, Boolean canDelete, Set<UUID> categoryIds,
                           List<PropertyBody> properties, List<LinkBody> links, List<BinaryLinkBody> binaryLinks,
                           Set<UUID> transitionIds, Set<UUID> stateMachineStartIds, List<AssignmentView> assignments, String version) {}

    public record AssignmentView(String principalType, UUID principalId) {}

    /** A role and who holds it; in a changeset, with its version there (an opaque token, sent back when saving it). */
    public record RoleView(UUID id, UUID itemTypeId, String name, String description, Kind kind, boolean canDelete,
                           Set<UUID> categoryIds, List<PropertyBody> properties, List<LinkBody> links, List<BinaryLinkBody> binaryLinks,
                           Set<UUID> transitionIds, Set<UUID> stateMachineStartIds, List<AssignmentView> assignments, String version) {}

    /** A role a principal holds: directly ({@code via} is the principal itself) or through a group. */
    public record HeldRoleView(UUID roleId, String name, UUID itemTypeId, Kind kind, AssignmentView via) {}

    public record ProblemsView(List<Problem> problems) {}

    private static final Set<String> PRINCIPAL_TYPES = Set.of("USER", "USER_GROUP");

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

    // --- Translation between the API's shape and the role's: RoleApi ---

    private RoleView view(Role role) {
        return RoleApi.view(role, roleService.getAssignments(role.id()));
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

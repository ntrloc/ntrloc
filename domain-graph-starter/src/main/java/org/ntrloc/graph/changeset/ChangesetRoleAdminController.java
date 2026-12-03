package org.ntrloc.graph.changeset;

import org.ntrloc.graph.db.partition.authorization.RoleAdminController.ProblemsView;
import org.ntrloc.graph.db.partition.authorization.RoleAdminController.RoleBody;
import org.ntrloc.graph.db.partition.authorization.RoleAdminController.RoleView;
import org.ntrloc.graph.db.partition.authorization.RoleApi;
import org.ntrloc.graph.db.partition.authorization.RoleValidator.InvalidRoleException;
import org.ntrloc.graph.db.partition.authorization.RoleWarnings;
import org.ntrloc.graph.db.partition.authorization.repository.Role;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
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

import java.util.List;
import java.util.Set;
import java.util.UUID;

// Roles as a changeset has them (docs/ntrloc-changesets-plan.md step 1.2): the same shapes as /api/admin/roles, at
// /api/changesets/{changesetId}/roles, admins only (ChangesetScope). A role is one element, who holds it included
// (docs/ntrloc-conformance-discussion-notes.md §51): it's read with its version, and saved or deleted whole, sending
// that version back in the data; if the role has changed in the changeset since, the change is refused (409) and the
// caller reads it again. Changes to different roles never clash.
@RestController
@RequestMapping("/api/changesets/{changesetId}/roles")
public class ChangesetRoleAdminController {

    /** Deleting a role names the version it was read at. */
    public record DeleteBody(String version) {}

    private static final Set<String> PRINCIPAL_TYPES = Set.of("USER", "USER_GROUP");

    private final ChangesetRoleService roles;
    private final RoleWarnings roleWarnings;
    private final ChangesetCategoryService categories;

    public ChangesetRoleAdminController(ChangesetRoleService roles, RoleWarnings roleWarnings, ChangesetCategoryService categories) {
        this.categories = categories;
        this.roles = roles;
        this.roleWarnings = roleWarnings;
    }

    @GetMapping
    List<RoleView> list(ChangesetScope scope, @RequestParam(required = false) UUID itemTypeId) {
        ChangesetRoles view = roles.roles(scope.changesetId());
        List<Role> listed = itemTypeId == null ? view.roles() : view.forItemType(itemTypeId);
        return listed.stream().map(r -> view(roles.role(scope.changesetId(), r.id()).orElseThrow())).toList();
    }

    @GetMapping("/{roleId}")
    RoleView get(ChangesetScope scope, @PathVariable UUID roleId) {
        return roles.role(scope.changesetId(), roleId).map(ChangesetRoleAdminController::view).orElseThrow(() -> notFound("role"));
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    RoleView create(ChangesetScope scope, @RequestBody RoleBody body) {
        requirePrincipalTypes(body);
        return view(roles.create(scope, RoleApi.role(null, body), RoleApi.assignments(null, body)));
    }

    @PutMapping("/{roleId}")
    RoleView save(ChangesetScope scope, @PathVariable UUID roleId, @RequestBody RoleBody body) {
        requireVersion(body.version());
        requirePrincipalTypes(body);
        return roles.save(scope, RoleApi.role(roleId, body), RoleApi.assignments(roleId, body), body.version())
                .map(ChangesetRoleAdminController::view).orElseThrow(() -> notFound("role"));
    }

    @DeleteMapping("/{roleId}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void delete(ChangesetScope scope, @PathVariable UUID roleId, @RequestBody DeleteBody body) {
        requireVersion(body.version());
        roles.delete(scope, roleId, body.version()).orElseThrow(() -> notFound("role"));
    }

    /** As /api/admin/roles/{id}/warnings, for the changeset's roles. */
    @GetMapping("/{roleId}/warnings")
    List<RoleWarnings.Warning> warnings(ChangesetScope scope, @PathVariable UUID roleId) {
        ChangesetRoles view = roles.roles(scope.changesetId());
        Role role = view.find(roleId).orElseThrow(() -> notFound("role"));
        return roleWarnings.forRole(role, categories.roleSet(scope.changesetId()));
    }

    /** As /api/admin/roles/unseen, for the changeset's roles. */
    @GetMapping("/unseen")
    List<RoleWarnings.Unseen> unseen(ChangesetScope scope, @RequestParam UUID itemTypeId) {
        return roleWarnings.unseen(itemTypeId, categories.roleSet(scope.changesetId()));
    }

    @ExceptionHandler(InvalidRoleException.class)
    ResponseEntity<ProblemsView> invalidRole(InvalidRoleException e) {
        return ResponseEntity.badRequest().body(new ProblemsView(e.problems()));
    }

    private static RoleView view(ChangesetRoleService.VersionedRole r) {
        return RoleApi.view(r.role(), r.assignments(), r.version());
    }

    private static void requireVersion(String version) {
        if (version == null || version.isBlank()) throw new IllegalArgumentException("version is required: the role's, as it was read");
    }

    private static void requirePrincipalTypes(RoleBody body) {
        if (body.assignments() != null && body.assignments().stream().anyMatch(a -> !PRINCIPAL_TYPES.contains(a.principalType()))) {
            throw new IllegalArgumentException("principalType must be USER or USER_GROUP");
        }
    }

    private static ResponseStatusException notFound(String what) {
        return new ResponseStatusException(HttpStatus.NOT_FOUND, "no such " + what);
    }
}

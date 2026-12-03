package org.ntrloc.graph.changeset;

import org.ntrloc.graph.db.partition.security.UserAdminController.UserGroupMembershipView;
import org.ntrloc.graph.db.partition.security.UserGroupAdminController.AddMemberRequest;
import org.ntrloc.graph.db.partition.security.UserGroupAdminController.CreateUserGroupRequest;
import org.ntrloc.graph.db.partition.security.UserGroupAdminController.MemberView;
import org.ntrloc.graph.db.partition.security.UserGroupAdminController.UpdateParentRequest;
import org.ntrloc.graph.db.partition.security.UserGroupAdminController.UpdateUserGroupRequest;
import org.ntrloc.graph.db.partition.security.UserGroupAdminController.UserGroupView;
import org.ntrloc.graph.db.partition.security.repository.UserGroupStore.UserGroupRow;
import org.ntrloc.graph.db.partition.security.repository.UserStore;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

import java.util.Comparator;
import java.util.List;
import java.util.UUID;

// Groups and memberships inside a changeset (docs/ntrloc-drafts-plan.md step 2.4): the same shapes as
// UserGroupAdminController and AccessAdminController's user-groups listing, at /api/changesets/{changesetId}/admin,
// reading and changing the changeset's groups. Admins only. Plus restore, for a group the changeset deleted.
@RestController
@RequestMapping("/api/changesets/{changesetId}/admin")
public class ChangesetUserGroupsAdminController {

    private static final String GROUP_NOT_FOUND = "UserGroup not found";

    private final ChangesetUserService changesetUserService;
    private final UserStore userStore;

    public ChangesetUserGroupsAdminController(ChangesetUserService changesetUserService, UserStore userStore) {
        this.changesetUserService = changesetUserService;
        this.userStore = userStore;
    }

    @GetMapping("/user-groups")
    List<UserGroupView> list(ChangesetScope scope) {
        requireAdmin(scope);
        ChangesetGroups groups = changesetUserService.groups(scope.changesetId());
        return groups.groups().stream().map(g -> view(groups, g)).toList();
    }

    // The live groups the changeset deletes, where live has them, so a screen can show them and offer restore.
    @GetMapping("/user-groups/deleted")
    List<UserGroupView> deleted(ChangesetScope scope) {
        requireAdmin(scope);
        return changesetUserService.deletedLiveGroups(scope.changesetId()).stream().map(e -> {
            UserGroupRow g = e.getKey();
            return new UserGroupView(g.id(), g.name(), e.getValue(), g.parentId() == null ? List.of() : List.of(g.parentId()));
        }).toList();
    }

    @PostMapping("/user-groups")
    UserGroupView create(ChangesetScope scope, @RequestBody CreateUserGroupRequest body) {
        requireAdmin(scope);
        return view(scope, changesetUserService.createGroup(scope, body.name(), body.parentUserGroupId()));
    }

    @PutMapping("/user-groups/{groupId}")
    UserGroupView rename(ChangesetScope scope, @PathVariable UUID groupId, @RequestBody UpdateUserGroupRequest body) {
        requireAdmin(scope);
        return view(scope, changesetUserService.renameGroup(scope, groupId, body.name()));
    }

    @PutMapping("/user-groups/{groupId}/parent")
    UserGroupView move(ChangesetScope scope, @PathVariable UUID groupId, @RequestBody UpdateParentRequest body) {
        requireAdmin(scope);
        return view(scope, changesetUserService.moveGroup(scope, groupId, body.parentUserGroupId()));
    }

    // As live: a group with subgroups is refused (409) unless force=true, which deletes them too.
    @DeleteMapping("/user-groups/{groupId}")
    ResponseEntity<Void> delete(ChangesetScope scope, @PathVariable UUID groupId, @RequestParam(name = "force", defaultValue = "false") boolean force) {
        requireAdmin(scope);
        changesetUserService.deleteGroup(scope, groupId, force);
        return ResponseEntity.noContent().build();
    }

    @PostMapping("/user-groups/{groupId}/restore")
    UserGroupView restore(ChangesetScope scope, @PathVariable UUID groupId) {
        requireAdmin(scope);
        return view(scope, changesetUserService.restoreGroup(scope, groupId));
    }

    @GetMapping("/user-groups/{groupId}/members")
    List<MemberView> members(ChangesetScope scope, @PathVariable UUID groupId) {
        requireAdmin(scope);
        ChangesetGroups groups = changesetUserService.groups(scope.changesetId());
        if (groups.find(groupId).isEmpty()) throw new ResponseStatusException(HttpStatus.NOT_FOUND, GROUP_NOT_FOUND);
        return userStore.findUsersByIds(groups.members(groupId)).stream()
                .sorted(Comparator.comparing(UserStore.UserRow::displayName))
                .map(u -> new MemberView(u.id(), u.displayName(), u.email(), u.isAdmin()))
                .toList();
    }

    @PostMapping("/user-groups/{groupId}/members")
    ResponseEntity<Void> addMember(ChangesetScope scope, @PathVariable UUID groupId, @RequestBody AddMemberRequest body) {
        requireAdmin(scope);
        if (body.userId() == null) throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "userId is required");
        changesetUserService.addMember(scope, body.userId(), groupId);
        return ResponseEntity.noContent().build();
    }

    @DeleteMapping("/user-groups/{groupId}/members/{userId}")
    ResponseEntity<Void> removeMember(ChangesetScope scope, @PathVariable UUID groupId, @PathVariable UUID userId) {
        requireAdmin(scope);
        changesetUserService.removeMember(scope, userId, groupId);
        return ResponseEntity.noContent().build();
    }

    @GetMapping("/users/{userId}/user-groups")
    List<UserGroupMembershipView> groupsOf(ChangesetScope scope, @PathVariable UUID userId) {
        requireAdmin(scope);
        return changesetUserService.groups(scope.changesetId()).groupsOf(userId).stream()
                .map(g -> new UserGroupMembershipView(g.id(), g.name())).toList();
    }

    private UserGroupView view(ChangesetScope scope, UserGroupRow group) {
        return view(changesetUserService.groups(scope.changesetId()), group);
    }

    private static UserGroupView view(ChangesetGroups groups, UserGroupRow g) {
        return new UserGroupView(g.id(), g.name(), groups.members(g.id()).size(), g.parentId() == null ? List.of() : List.of(g.parentId()));
    }

    private static void requireAdmin(ChangesetScope scope) {
        if (!scope.user().isAdmin()) throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Only admins can manage groups");
    }
}

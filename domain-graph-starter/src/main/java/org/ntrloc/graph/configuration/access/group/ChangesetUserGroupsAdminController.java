/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package org.ntrloc.graph.configuration.access.group;

import org.ntrloc.graph.configuration.changeset.ChangesetScope;
import org.ntrloc.graph.security.identity.user.UserAdminController.UserGroupMembershipView;
import org.ntrloc.graph.configuration.access.group.UserGroupAdminController.MemberView;
import org.ntrloc.graph.configuration.access.group.UserGroupStore.UserGroupRecord;
import org.ntrloc.graph.security.identity.user.UserStore;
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

/**
 * Groups and memberships as a changeset has them, at /api/changesets/{changesetId}/admin, admins only: the only place
 * they change. A group is one element, its direct members included: read with its version, and every change to it --
 * its name and parent, deleting or restoring it, adding or removing a member -- sends that version back in the data; if
 * the group has changed in the changeset since, the change is refused (409). Changes to different groups never clash.
 */
@RestController
@RequestMapping({"/api/changesets/{changesetId}/admin", "/api/sandbox/{sandboxId}/changeset/admin"})
public class ChangesetUserGroupsAdminController {

    /**
     * A group as the changeset has it, with its version.
     *
     * @param id its id
     * @param name its name
     * @param memberCount how many members it has
     * @param parentIds its parent, or nothing for the root
     * @param version its version
     */
    public record GroupView(UUID id, String name, int memberCount, List<UUID> parentIds, String version) {}

    /**
     * A group to make.
     *
     * @param name its name
     * @param parentUserGroupId its parent
     */
    public record CreateBody(String name, UUID parentUserGroupId) {}

    /**
     * The group's name and parent, saved together.
     *
     * @param name its name
     * @param parentUserGroupId its parent
     * @param version the version it was read at
     */
    public record SaveBody(String name, UUID parentUserGroupId, String version) {}

    /**
     * A change carrying only the group's version.
     *
     * @param version the version it was read at
     */
    public record VersionBody(String version) {}

    /**
     * A member to add or remove.
     *
     * @param userId the user
     * @param version the group's version it was read at
     */
    public record MemberBody(UUID userId, String version) {}

    /**
     * What a change to a group answers with: its new version.
     *
     * @param version the new version
     */
    public record VersionView(String version) {}

    private static final String GROUP_NOT_FOUND = "UserGroup not found";

    private final ChangesetUserService changesetUserService;
    private final UserStore userStore;

    /**
     * Creates the controller.
     *
     * @param changesetUserService the changeset's groups
     * @param userStore names members
     */
    public ChangesetUserGroupsAdminController(ChangesetUserService changesetUserService, UserStore userStore) {
        this.changesetUserService = changesetUserService;
        this.userStore = userStore;
    }

    @GetMapping("/user-groups")
    List<GroupView> list(ChangesetScope scope) {
        requireAdmin(scope);
        ChangesetGroups groups = changesetUserService.groups(scope.changesetId());
        return groups.groups().stream().map(g -> view(scope, groups, g)).toList();
    }

    /** The live groups the changeset deletes, where live has them, so a screen can show them and offer restore. */
    @GetMapping("/user-groups/deleted")
    List<GroupView> deleted(ChangesetScope scope) {
        requireAdmin(scope);
        return changesetUserService.deletedLiveGroups(scope.changesetId()).stream().map(e -> {
            UserGroupRecord g = e.getKey();
            return new GroupView(g.id(), g.name(), e.getValue(), g.parentId() == null ? List.of() : List.of(g.parentId()),
                    changesetUserService.versionOf(scope.changesetId(), g.id()));
        }).toList();
    }

    @PostMapping("/user-groups")
    GroupView create(ChangesetScope scope, @RequestBody CreateBody body) {
        requireAdmin(scope);
        return view(scope, changesetUserService.createGroup(scope, body.name(), body.parentUserGroupId()));
    }

    @PutMapping("/user-groups/{groupId}")
    GroupView save(ChangesetScope scope, @PathVariable UUID groupId, @RequestBody SaveBody body) {
        requireAdmin(scope);
        return view(scope, changesetUserService.saveGroup(scope, groupId, body.name(), body.parentUserGroupId(), body.version()));
    }

    /** As live: a group with subgroups is refused (409) unless force=true, which deletes them too. */
    @DeleteMapping("/user-groups/{groupId}")
    VersionView delete(ChangesetScope scope, @PathVariable UUID groupId, @RequestParam(name = "force", defaultValue = "false") boolean force,
                       @RequestBody VersionBody body) {
        requireAdmin(scope);
        return new VersionView(changesetUserService.deleteGroup(scope, groupId, force, body.version()));
    }

    @PostMapping("/user-groups/{groupId}/restore")
    GroupView restore(ChangesetScope scope, @PathVariable UUID groupId, @RequestBody VersionBody body) {
        requireAdmin(scope);
        return view(scope, changesetUserService.restoreGroup(scope, groupId, body.version()));
    }

    @GetMapping("/user-groups/{groupId}/members")
    List<MemberView> members(ChangesetScope scope, @PathVariable UUID groupId) {
        requireAdmin(scope);
        ChangesetGroups groups = changesetUserService.groups(scope.changesetId());
        if (groups.find(groupId).isEmpty()) throw new ResponseStatusException(HttpStatus.NOT_FOUND, GROUP_NOT_FOUND);
        return userStore.findUsersByIds(groups.members(groupId)).stream()
                .sorted(Comparator.comparing(UserStore.UserRecord::displayName))
                .map(u -> new MemberView(u.id(), u.displayName(), u.email(), u.isAdmin()))
                .toList();
    }

    @PostMapping("/user-groups/{groupId}/members")
    VersionView addMember(ChangesetScope scope, @PathVariable UUID groupId, @RequestBody MemberBody body) {
        requireAdmin(scope);
        if (body.userId() == null) throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "userId is required");
        return new VersionView(changesetUserService.addMember(scope, body.userId(), groupId, body.version()));
    }

    @DeleteMapping("/user-groups/{groupId}/members/{userId}")
    VersionView removeMember(ChangesetScope scope, @PathVariable UUID groupId, @PathVariable UUID userId, @RequestBody VersionBody body) {
        requireAdmin(scope);
        return new VersionView(changesetUserService.removeMember(scope, userId, groupId, body.version()));
    }

    @GetMapping("/users/{userId}/user-groups")
    List<UserGroupMembershipView> groupsOf(ChangesetScope scope, @PathVariable UUID userId) {
        requireAdmin(scope);
        return changesetUserService.groups(scope.changesetId()).groupsOf(userId).stream()
                .map(g -> new UserGroupMembershipView(g.id(), g.name())).toList();
    }

    private GroupView view(ChangesetScope scope, ChangesetUserService.SavedGroup saved) {
        ChangesetGroups groups = changesetUserService.groups(scope.changesetId());
        UserGroupRecord g = saved.group();
        return new GroupView(g.id(), g.name(), groups.members(g.id()).size(), g.parentId() == null ? List.of() : List.of(g.parentId()), saved.version());
    }

    private GroupView view(ChangesetScope scope, ChangesetGroups groups, UserGroupRecord g) {
        return new GroupView(g.id(), g.name(), groups.members(g.id()).size(), g.parentId() == null ? List.of() : List.of(g.parentId()),
                changesetUserService.versionOf(scope.changesetId(), g.id()));
    }

    private static void requireAdmin(ChangesetScope scope) {
        if (!scope.user().isAdmin()) throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Only admins can manage groups");
    }
}

/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package org.ntrloc.graph.configuration.access.group;

import org.ntrloc.graph.security.identity.principal.ExternalPrincipalResolver;

import org.springframework.http.HttpStatus;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

import java.util.List;
import java.util.UUID;

/** Groups and memberships in live, read-only: they change only through a changeset. */
@RestController
@RequestMapping("/api/admin/user-groups")
public class UserGroupAdminController {

    private static final String GROUP_NOT_FOUND = "UserGroup not found";

    /**
     * parentIds holds the group's one parent, or nothing for the root ("everyone").
     *
     * @param id its id
     * @param name its name
     * @param memberCount how many members it has
     * @param parentIds its parent, or nothing for the root
     */
    public record UserGroupView(UUID id, String name, int memberCount, List<UUID> parentIds) {}

    /**
     * A member of a group.
     *
     * @param id its id
     * @param displayName their name
     * @param email their email
     * @param isAdmin whether they are an admin
     */
    public record MemberView(UUID id, String displayName, String email, boolean isAdmin) {}

    private final UserGroupStore userGroupStore;
    private final ExternalPrincipalResolver principalResolver;

    /**
     * Creates the controller.
     *
     * @param userGroupStore the groups
     * @param principalResolver who is asking
     */
    public UserGroupAdminController(UserGroupStore userGroupStore, ExternalPrincipalResolver principalResolver) {
        this.userGroupStore = userGroupStore;
        this.principalResolver = principalResolver;
    }

    @GetMapping
    List<UserGroupView> listUserGroups(Authentication authentication) {
        requireAdmin(authentication);
        return userGroupStore.listUserGroups().stream()
                .map(this::toView)
                .toList();
    }

    private UserGroupView toView(UserGroupStore.UserGroupRecord g) {
        var parentIds = g.parentId() == null ? List.<UUID>of() : List.of(g.parentId());
        return new UserGroupView(g.id(), g.name(), userGroupStore.listUserGroupMembers(g.id()).size(), parentIds);
    }

    @GetMapping("/{groupId}/members")
    List<MemberView> listMembers(@PathVariable("groupId") UUID groupId,
                                 Authentication authentication) {
        requireAdmin(authentication);
        userGroupStore.findUserGroupById(groupId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, GROUP_NOT_FOUND));
        return userGroupStore.listUserGroupMembers(groupId).stream()
                .map(u -> new MemberView(u.id(), u.displayName(), u.email(), u.isAdmin()))
                .toList();
    }

    private void requireAdmin(Authentication authentication) {
        var principal = principalResolver.resolve(authentication);
        if (!principal.isAdmin()) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Only admins can manage groups");
        }
    }
}

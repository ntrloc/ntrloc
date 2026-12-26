/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package org.ntrloc.graph.security.identity.user;

import org.ntrloc.graph.configuration.access.AccessService;
import org.ntrloc.graph.configuration.access.role.RoleService;
import org.ntrloc.graph.configuration.changelog.ChangeLog;
import org.ntrloc.graph.configuration.access.group.UserGroupStore;
import org.ntrloc.graph.configuration.access.group.UserGroupStore.UserGroupRecord;
import org.ntrloc.graph.security.identity.user.UserStore.UserRecord;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Users and groups as a whole: every change to them goes through here, each in one transaction, so the change and its
 * changelog entry (UserStore writes it) commit or roll back together. Removing a user or group also removes their
 * grants, since grant tables refer to principals by a bare UUID and nothing cascades; the changelog gets one entry for
 * the deletion, listing what went with it.
 */
@Service
public class UserService {

    private static final String PRINCIPAL_USER_GROUP = "USER_GROUP";

    private final UserStore userStore;
    private final UserGroupStore userGroupStore;
    private final AccessService accessService;
    private final RoleService roleService;
    private final ChangeLog changeLog;

    /**
     * Creates the service.
     *
     * @param userStore the users
     * @param userGroupStore the groups
     * @param accessService removes a principal's grants
     * @param roleService removes a principal's roles
     * @param changeLog records deletions
     */
    public UserService(UserStore userStore, UserGroupStore userGroupStore, AccessService accessService, RoleService roleService,
                       ChangeLog changeLog) {
        this.userStore = userStore;
        this.userGroupStore = userGroupStore;
        this.accessService = accessService;
        this.roleService = roleService;
        this.changeLog = changeLog;
    }

    /**
     * Creates a user.
     *
     * @param displayName their display name
     * @param email their email
     * @param isAdmin whether they're an admin
     * @return the user
     */
    @Transactional
    public UserRecord createUser(String displayName, String email, boolean isAdmin) {
        return userStore.createUser(displayName, email, isAdmin);
    }

    /**
     * Updates a user's details.
     *
     * @param userId the user
     * @param displayName their display name
     * @param email their email
     * @param isAdmin whether they're an admin
     */
    @Transactional
    public void updateUser(UUID userId, String displayName, String email, boolean isAdmin) {
        userStore.updateUser(userId, displayName, email, isAdmin);
    }

    /**
     * Creates a group at the top of the tree.
     *
     * @param name its name
     * @return the group
     */
    @Transactional
    public UserGroupRecord createRootUserGroup(String name) {
        return userGroupStore.createRootUserGroup(name);
    }

    /**
     * Creates a group.
     *
     * @param name its name
     * @param parentId its parent group
     * @return the group
     */
    @Transactional
    public UserGroupRecord createUserGroup(String name, UUID parentId) {
        return userGroupStore.createUserGroup(name, parentId);
    }

    /**
     * With a given id: a group a draft created keeps its id when the draft is applied.
     *
     * @param id its id
     * @param name its name
     * @param parentId its parent group
     * @return the group
     */
    @Transactional
    public UserGroupRecord createUserGroup(UUID id, String name, UUID parentId) {
        return userGroupStore.createUserGroup(id, name, parentId);
    }

    /**
     * Renames a group.
     *
     * @param groupId the group
     * @param name its new name
     * @return the group
     */
    @Transactional
    public UserGroupRecord renameUserGroup(UUID groupId, String name) {
        return userGroupStore.updateUserGroup(groupId, name);
    }

    /**
     * Moves a group under another.
     *
     * @param groupId the group
     * @param parentId its new parent
     */
    @Transactional
    public void setParent(UUID groupId, UUID parentId) {
        userGroupStore.setParent(groupId, parentId);
    }

    /** Group names are checked once the caller's transaction ends, or at checkGroupNames: for applying a draft. */
    @Transactional(propagation = Propagation.MANDATORY)
    public void deferGroupNameCheck() {
        userGroupStore.deferNameCheck();
    }

    /** Checks the names written since deferGroupNameCheck, now; from here on each write is checked as it's made. */
    @Transactional(propagation = Propagation.MANDATORY)
    public void checkGroupNames() {
        userGroupStore.checkNames();
    }

    /**
     * Adds a user to a group.
     *
     * @param userId the user
     * @param groupId the group
     */
    @Transactional
    public void addMember(UUID userId, UUID groupId) {
        userGroupStore.addUserToUserGroup(userId, groupId);
    }

    /**
     * Removes a user from a group.
     *
     * @param userId the user
     * @param groupId the group
     */
    @Transactional
    public void removeMember(UUID userId, UUID groupId) {
        userGroupStore.removeUserFromUserGroup(userId, groupId);
    }

    /**
     * Adds every user to a group.
     *
     * @param groupId the group
     */
    @Transactional
    public void addEveryUser(UUID groupId) {
        userGroupStore.addAllUsersToUserGroup(groupId);
    }

    /**
     * Deletes a user, with their grants and roles; one changelog entry lists what went with them.
     *
     * @param userId the user
     */
    @Transactional
    public void deleteUser(UUID userId) {
        UserRecord user = userStore.findUserById(userId).orElseThrow();
        List<Map<String, Object>> groups = userGroupStore.getUserGroupsForUser(userId).stream()
                .map(g -> Map.<String, Object>of("id", g.id(), "name", g.name())).toList();
        Map<String, Object> before = new LinkedHashMap<>();
        before.put("displayName", user.displayName());
        before.put("email", user.email());
        before.put("isAdmin", user.isAdmin());
        before.put("groups", groups);
        before.put("grants", accessService.getPermissions("USER", userId));
        userStore.deleteUser(userId);
        accessService.deleteGrantsForPrincipals("USER", List.of(userId));
        roleService.removeAssignmentsForPrincipals("USER", List.of(userId));
        List<UUID> refs = new ArrayList<>(List.of(userId));
        groups.forEach(g -> refs.add((UUID) g.get("id")));
        changeLog.append("user.deleted", "user:" + userId, refs, before, null);
    }

    /**
     * Deletes the group with its grants. A group with subgroups is refused (UserGroupStore.HasSubgroupsException)
     * unless forced, which deletes the subgroups and their grants too. One changelog entry per group deleted.
     *
     * @param groupId the group
     * @param force whether to delete its subgroups too
     */
    @Transactional
    public void deleteUserGroup(UUID groupId, boolean force) {
        List<Map.Entry<UUID, Map<String, Object>>> deleting = new ArrayList<>();
        for (UUID id : userGroupStore.subtreeOf(groupId)) {
            UserGroupRecord group = userGroupStore.findUserGroupById(id).orElseThrow();
            Map<String, Object> before = new LinkedHashMap<>();
            before.put("name", group.name());
            before.put("parentId", group.parentId());
            before.put("parentName", group.parentId() == null ? null : userGroupStore.findUserGroupById(group.parentId()).map(UserGroupRecord::name).orElse(null));
            before.put("members", userGroupStore.listUserGroupMembers(id).stream()
                    .map(u -> Map.<String, Object>of("id", u.id(), "name", u.displayName())).toList());
            before.put("grants", accessService.getPermissions(PRINCIPAL_USER_GROUP, id));
            deleting.add(Map.entry(id, before));
        }
        List<UUID> deleted = userGroupStore.deleteUserGroup(groupId, force);
        accessService.deleteGrantsForPrincipals(PRINCIPAL_USER_GROUP, deleted);
        roleService.removeAssignmentsForPrincipals(PRINCIPAL_USER_GROUP, deleted);
        for (var entry : deleting) {
            List<UUID> refs = new ArrayList<>(List.of(entry.getKey()));
            if (entry.getValue().get("parentId") instanceof UUID parent) refs.add(parent);
            @SuppressWarnings("unchecked")
            var members = (List<Map<String, Object>>) entry.getValue().get("members");
            members.forEach(m -> refs.add((UUID) m.get("id")));
            changeLog.append("group.deleted", "group:" + entry.getKey(), refs, entry.getValue(), null);
        }
    }
}

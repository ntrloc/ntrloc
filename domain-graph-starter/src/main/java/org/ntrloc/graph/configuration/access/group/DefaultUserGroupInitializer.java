/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package org.ntrloc.graph.configuration.access.group;

import jakarta.annotation.PostConstruct;
import org.ntrloc.graph.configuration.changelog.ChangeEntries;
import org.ntrloc.graph.security.identity.user.UserService;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.boot.sql.init.dependency.DependsOnDatabaseInitialization;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Component;

import java.util.UUID;

/** Creates the default user group at startup, after the migrations (@DependsOnDatabaseInitialization). */
@Component
@DependsOnDatabaseInitialization
public class DefaultUserGroupInitializer {

    /** The default group's name. */
    public static final String DEFAULT_GROUP_NAME = "everyone";
    private final UserGroupStore userGroupStore;
    private final UserService userService;

    /**
     * Creates the initializer.
     *
     * @param userGroupStore the groups
     * @param userService makes the group
     */
    public DefaultUserGroupInitializer(UserGroupStore userGroupStore, UserService userService) {
        this.userGroupStore = userGroupStore;
        this.userService = userService;
    }

    @PostConstruct
    void ensureUserGroupExists() {
        if (userGroupStore.findUserGroupByName(DEFAULT_GROUP_NAME).isEmpty()) {
            ChangeEntries.withSource("startup", () -> userService.createRootUserGroup(DEFAULT_GROUP_NAME));
        }
    }

    @EventListener(ApplicationReadyEvent.class)
    void populateAfterStartup() {
        var group = userGroupStore.findUserGroupByName(DEFAULT_GROUP_NAME).orElseThrow();
        ChangeEntries.withSource("startup", () -> {
            userService.addEveryUser(group.id());
        });
    }

    /**
     * The default group's id.
     *
     * @return the id
     */
    public UUID getDefaultUserGroupId() {
        return userGroupStore.findUserGroupByName(DEFAULT_GROUP_NAME).orElseThrow().id();
    }

    /**
     * Every way of creating a user calls this, so nobody is left without the default group; calling it twice is
     * harmless.
     *
     * @param userId the user
     */
    public void addUserToDefaultUserGroup(UUID userId) {
        userService.addMember(userId, getDefaultUserGroupId());
    }
}

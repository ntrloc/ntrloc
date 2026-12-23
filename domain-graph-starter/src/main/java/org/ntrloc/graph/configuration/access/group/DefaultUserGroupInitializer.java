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

// @DependsOnDatabaseInitialization (not a literal @DependsOn on Flyway's own bean name) is Boot's
// purpose-built mechanism for this: FlywayAutoConfiguration already @Imports
// DatabaseInitializationDependencyConfigurer, which wires a real BeanDefinition-level dependsOn
// from any bean carrying this annotation onto whatever DatabaseInitializerDetector finds (Flyway's
// migration bean) -- guaranteed ordering, not an assumption about JdbcClient bean wiring. Needed
// because ensureUserGroupExists() below is the only DML left running at boot now that schema_* tables
// are Flyway-managed rather than always-already-there via the old *Initializer @PostConstruct DDL.
@Component
@DependsOnDatabaseInitialization
public class DefaultUserGroupInitializer {

    public static final String DEFAULT_GROUP_NAME = "everyone";
    private final UserGroupStore userGroupStore;
    private final UserService userService;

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

    public UUID getDefaultUserGroupId() {
        return userGroupStore.findUserGroupByName(DEFAULT_GROUP_NAME).orElseThrow().id();
    }

    // Every user-creation path (UserAdminController, LocalAccountSeeder, and the tests' seeding)
    // must call this so nobody ends up uncovered until the next
    // restart's populateAfterStartup backfill catches them -- addUserToUserGroup is itself idempotent
    // (ON CONFLICT DO NOTHING) so calling this twice for the same user is harmless. A caller that
    // constructor-injects DefaultUserGroupInitializer is guaranteed ensureUserGroupExists() has already run
    // (Spring fully initializes a bean, @PostConstruct included, before handing it to a dependent
    // bean's constructor), so getDefaultUserGroupId() below never races the group's own creation.
    public void addUserToDefaultUserGroup(UUID userId) {
        userService.addMember(userId, getDefaultUserGroupId());
    }
}

/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package org.ntrloc.graph.configuration.access;

import org.ntrloc.graph.configuration.access.role.Role;
import org.ntrloc.graph.configuration.access.group.DefaultUserGroupInitializer;
import org.ntrloc.graph.configuration.access.role.RoleService;
import org.ntrloc.graph.configuration.schema.type.SchemaService;
import org.ntrloc.graph.configuration.schema.mutation.CreateItemDefinitionMutation;
import org.ntrloc.graph.configuration.access.group.UserGroupStore;
import org.ntrloc.graph.configuration.changelog.ChangeEntries;
import org.ntrloc.graph.security.identity.user.UserService;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.sql.init.dependency.DependsOnDatabaseInitialization;
import org.springframework.context.annotation.DependsOn;
import org.springframework.stereotype.Component;

import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Collectors;

@Component
@ConditionalOnProperty(prefix = "graph.test", name = "seed-data", havingValue = "true")
@DependsOn("schemaService")
@DependsOnDatabaseInitialization
public class AuthorizationTestDataInitializer implements ApplicationRunner {

    private final SchemaService schemaService;
    private final UserGroupStore userGroupStore;
    private final UserService userService;
    private final AccessService accessService;
    private final RoleService roleService;
    private final DefaultUserGroupInitializer defaultUserGroupInitializer;

    public AuthorizationTestDataInitializer(SchemaService schemaService, UserGroupStore userGroupStore, UserService userService,
                                             AccessService accessService, RoleService roleService,
                                             DefaultUserGroupInitializer defaultUserGroupInitializer) {
        this.schemaService = schemaService;
        this.userGroupStore = userGroupStore;
        this.userService = userService;
        this.accessService = accessService;
        this.roleService = roleService;
        this.defaultUserGroupInitializer = defaultUserGroupInitializer;
    }

    // Not @PostConstruct: applyMutations() below publishes SchemaChangeEvent, and
    // RegisterStore's @EventListener reaction to it (creating this type's register
    // table) isn't wired up until every singleton has finished construction. ApplicationRunner
    // guarantees this runs after the whole context -- including that listener -- is ready.
    @Override
    public void run(ApplicationArguments args) {
        ChangeEntries.withSource("test data", this::createTestData);
    }

    private void createTestData() {
        // Test item types are created through the real mutation pipeline (not raw DDL) so
        // SchemaService's cache stays consistent — it has no external invalidation hook
        // besides applyMutations. AclTestUnmarkedDoc deliberately gets no category assignment at
        // all, to prove admins bypass the default-deny behavior that blocks everyone else.
        schemaService.applyMutations(List.of(
                new CreateItemDefinitionMutation("AclTestPublicDoc", "ACL tracer bullet: group-granted type", List.of(), null, false, null),
                new CreateItemDefinitionMutation("AclTestConfidentialDoc", "ACL tracer bullet: user-granted type", List.of(), null, false, null),
                new CreateItemDefinitionMutation("AclTestUnmarkedDoc", "ACL tracer bullet: no category assigned, admin-only", List.of(), null, false, null)
        ));

        Map<String, UUID> itemsByName = schemaService.getAdminSchema().items().stream()
                .collect(Collectors.toMap(item -> item.name(), item -> item.id()));
        UUID publicDocId = itemsByName.get("AclTestPublicDoc");
        UUID confidentialDocId = itemsByName.get("AclTestConfidentialDoc");

        var alice = userService.createUser("Alice (viewer group member)", "alice@example.com", false);
        var bob = userService.createUser("Bob (viewer group member)", "bob@example.com", false);
        var carol = userService.createUser("Carol (holds a role directly, no group)", "carol@example.com", false);
        var root = userService.createUser("Root (admin)", "root@example.com", true);
        defaultUserGroupInitializer.addUserToDefaultUserGroup(alice.id());
        defaultUserGroupInitializer.addUserToDefaultUserGroup(bob.id());
        defaultUserGroupInitializer.addUserToDefaultUserGroup(carol.id());
        defaultUserGroupInitializer.addUserToDefaultUserGroup(root.id());

        var viewers = userService.createUserGroup("viewers", userGroupStore.findUserGroupByName(DefaultUserGroupInitializer.DEFAULT_GROUP_NAME).orElseThrow().id());
        userService.addMember(alice.id(), viewers.id());
        userService.addMember(bob.id(), viewers.id());

        // Access comes only from roles (docs/ntrloc-roles-plan.md A.4): the viewers group sees public docs, Carol
        // confidential ones, and nobody but admins sees the unmarked type.
        viewerRole(publicDocId, "Public doc viewers", "USER_GROUP", viewers.id());
        viewerRole(confidentialDocId, "Confidential doc viewers", "USER", carol.id());
    }

    private void viewerRole(UUID itemTypeId, String name, String principalType, UUID principalId) {
        UUID category = accessService.createCategory(name, "test data", "ITEM_TYPE", itemTypeId).id();
        Role role = roleService.createRole(new Role(null, itemTypeId, name, null, Role.Kind.VIEWER, false, java.util.Set.of(category),
                List.of(), List.of(), java.util.Set.of(), java.util.Set.of()));
        roleService.assign(role.id(), principalType, principalId);
    }
}

/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package org.ntrloc.graph.configuration.access.role;

import org.ntrloc.graph.configuration.access.AccessService;
import org.junit.jupiter.api.Test;
import org.ntrloc.graph.AbstractIntegrationTest;
import org.ntrloc.graph.inventory.item.mutation.CoordinatorTestDomainInitializer;
import org.ntrloc.graph.configuration.access.role.Role.Kind;
import org.ntrloc.graph.configuration.access.role.Role.RoleLink;
import org.ntrloc.graph.configuration.access.role.Role.RoleProperty;
import org.ntrloc.graph.configuration.changelog.ChangeLog;
import org.ntrloc.graph.security.identity.user.UserStore;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.simple.JdbcClient;

import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.stream.IntStream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

// RoleService is the Role Store's one writer (docs/ntrloc-roles-plan.md A.1): a role is written and read
// back whole, and each change leaves one changelog entry.
class RoleServiceIntegrationTest extends AbstractIntegrationTest {

    @Autowired
    private RoleService roleService;

    @Autowired
    private AccessService accessService;

    @Autowired
    private UserStore userStore;

    @Autowired
    private ChangeLog changeLog;

    @Autowired
    private CoordinatorTestDomainInitializer fixture;

    @Autowired
    private JdbcClient jdbc;

    private UUID productCategory() {
        return accessService.createCategory("role-" + UUID.randomUUID(), "d", "ITEM_TYPE", fixture.productTypeId()).id();
    }

    private UUID contributorCategory() {
        return accessService.createCategory("role-" + UUID.randomUUID(), "d", "ITEM_TYPE", fixture.contributorTypeId()).id();
    }

    private UUID createUser() {
        return userStore.createUser("User", "role-" + UUID.randomUUID() + "@example.com", false).id();
    }

    private Role editor(String name, Set<UUID> categories) {
        return new Role(null, fixture.productTypeId(), name, "edits products", Kind.EDITOR, true, categories,
                List.of(RoleProperty.property(fixture.colorPropertyId()),
                        RoleProperty.property(fixture.namePropertyId())),
                List.of(new RoleLink(fixture.productPerspectiveId(), true, true, false, Set.of(contributorCategory()),
                        List.of(new RoleProperty(fixture.rolePropertyId(), null, Set.of(), null)),
                        List.of(new RoleProperty(fixture.rolePropertyId(), null, Set.of(), null)))),
                Set.of(), Set.of());
    }

    @Test
    void aRole_isReadBackWithEverythingItIncludes() {
        Role created = roleService.createRole(editor("Product editor " + UUID.randomUUID(), Set.of(productCategory(), productCategory())));

        Role read = roleService.getRole(created.id()).orElseThrow();

        assertThat(read).isEqualTo(created);
        assertThat(read.properties()).hasSize(2);
        assertThat(read.links().getFirst().properties()).hasSize(1);
        assertThat(roleService.getRolesForItemType(fixture.productTypeId())).contains(read);
    }

    @Test
    void aCreatorsPrefill_isKeptAsJson() {
        Role creator = new Role(null, fixture.productTypeId(), "Print stewards " + UUID.randomUUID(), null, Kind.CREATOR, false,
                Set.of(), List.of(new RoleProperty(fixture.colorPropertyId(), null, Set.of(), "\"RED\"")),
                List.of(), Set.of(), Set.of());

        Role read = roleService.getRole(roleService.createRole(creator).id()).orElseThrow();

        assertThat(read.properties().getFirst().prefillJson()).isEqualTo("\"RED\"");
    }

    @Test
    void updatingARole_replacesWhatItIncludes() {
        Role created = roleService.createRole(editor("Product editor " + UUID.randomUUID(), Set.of(productCategory())));
        UUID otherCategory = productCategory();
        Role changed = new Role(created.id(), created.itemTypeId(), created.name(), "narrower", Kind.EDITOR, false,
                Set.of(otherCategory), List.of(RoleProperty.property(fixture.namePropertyId())), List.of(), Set.of(), Set.of());

        Role read = roleService.updateRole(changed).orElseThrow();

        assertThat(read.categoryIds()).containsExactly(otherCategory);
        assertThat(read.properties()).containsExactly(RoleProperty.property(fixture.namePropertyId()));
        assertThat(read.links()).isEmpty();
        assertThat(read.canDelete()).isFalse();
    }

    @Test
    void aRolesKind_cantChange() {
        Role created = roleService.createRole(editor("Product editor " + UUID.randomUUID(), Set.of(productCategory())));
        Role asViewer = new Role(created.id(), created.itemTypeId(), created.name(), null, Kind.VIEWER, false,
                created.categoryIds(), List.of(), List.of(), Set.of(), Set.of());

        assertThatThrownBy(() -> roleService.updateRole(asViewer)).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void anInvalidRole_isntSaved() {
        Role noCategories = editor("No categories " + UUID.randomUUID(), Set.of());

        assertThatThrownBy(() -> roleService.createRole(noCategories)).isInstanceOf(RoleValidator.InvalidRoleException.class);
        assertThat(roleService.getRolesForItemType(fixture.productTypeId())).noneMatch(r -> r.name().equals(noCategories.name()));
    }

    @Test
    void roleNames_areUniquePerItemType() {
        String name = "Same name " + UUID.randomUUID();
        roleService.createRole(editor(name, Set.of(productCategory())));

        assertThatThrownBy(() -> roleService.createRole(editor(name, Set.of(productCategory()))))
                .isInstanceOf(DataIntegrityViolationException.class);
    }

    @Test
    void onlyEditors_mayDelete() {
        Role viewer = new Role(null, fixture.productTypeId(), "Viewer " + UUID.randomUUID(), null, Kind.VIEWER, true,
                Set.of(productCategory()), List.of(), List.of(), Set.of(), Set.of());

        assertThatThrownBy(() -> roleService.createRole(viewer)).isInstanceOf(RoleValidator.InvalidRoleException.class);
    }

    @Test
    void assignments_sayWhetherTheyChangedAnything() {
        Role role = roleService.createRole(editor("Product editor " + UUID.randomUUID(), Set.of(productCategory())));
        UUID user = createUser();

        assertThat(roleService.assign(role.id(), "USER", user)).isTrue();
        assertThat(roleService.assign(role.id(), "USER", user)).isFalse();
        assertThat(roleService.getAssignments(role.id())).containsExactly(new Role.Assignment(role.id(), "USER", user));

        assertThat(roleService.unassign(role.id(), "USER", user)).isTrue();
        assertThat(roleService.unassign(role.id(), "USER", user)).isFalse();
        assertThat(roleService.getAssignments(role.id())).isEmpty();
    }

    @Test
    void deletingARole_takesItsAssignmentsWithIt() {
        Role role = roleService.createRole(editor("Product editor " + UUID.randomUUID(), Set.of(productCategory())));
        roleService.assign(role.id(), "USER", createUser());

        assertThat(roleService.deleteRole(role.id())).isTrue();

        assertThat(roleService.getRole(role.id())).isEmpty();
        assertThat(roleService.getAssignments(role.id())).isEmpty();
        assertThat(roleService.deleteRole(role.id())).isFalse();
    }

    @Test
    void aCategoryTheRoleUses_cantBeDeleted_untilTheRoleLetsGoOfIt() {
        UUID kept = productCategory();
        UUID removed = productCategory();
        Role role = roleService.createRole(editor("Product editor " + UUID.randomUUID(), Set.of(kept, removed)));

        assertThatThrownBy(() -> accessService.deleteCategory(removed)).isInstanceOf(IllegalArgumentException.class);
        assertThat(roleService.getRole(role.id()).orElseThrow().categoryIds()).containsExactlyInAnyOrder(kept, removed);

        roleService.updateRole(editor(role.name(), Set.of(kept)).withId(role.id()));
        accessService.deleteCategory(removed);
        assertThat(roleService.getRole(role.id()).orElseThrow().categoryIds()).containsExactly(kept);
    }

    @Test
    void eachChange_leavesOneChangelogEntry() {
        UUID user = createUser();
        Role definition = editor("Product editor " + UUID.randomUUID(), Set.of(productCategory()));
        long start = changeLog.latestPosition();
        Role role = roleService.createRole(definition);
        long afterCreate = changeLog.latestPosition();
        roleService.assign(role.id(), "USER", user);
        roleService.deleteRole(role.id());

        assertThat(changeLog.entriesAfter(afterCreate)).extracting(ChangeLog.Entry::kind)
                .containsExactly("role.assigned", "role.deleted");
        assertThat(changeLog.entriesAfter(start)).extracting(ChangeLog.Entry::kind)
                .containsExactly("role.created", "role.assigned", "role.deleted");
    }

    // Each change recompiles the role's grants; changes to one role at the same time (an admin adding one
    // holder and removing another) must not trip over each other's grants.
    @Test
    void changesToOneRoleAtTheSameTime_allLand() {
        Role role = roleService.createRole(editor("Product editor " + UUID.randomUUID(), Set.of(productCategory())));
        List<UUID> users = IntStream.range(0, 8).mapToObj(i -> createUser()).toList();

        CompletableFuture.allOf(users.stream()
                .map(user -> CompletableFuture.runAsync(() -> roleService.assign(role.id(), "USER", user)))
                .toArray(CompletableFuture[]::new)).join();

        assertThat(roleService.getAssignments(role.id())).hasSize(8);
        assertThat(jdbc.sql("SELECT count(*) FROM category_grant WHERE role_id = :id").param("id", role.id())
                .query(Long.class).single()).isEqualTo(8);
    }
}

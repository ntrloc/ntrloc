/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package org.ntrloc.graph.configuration.access.grant;

import org.ntrloc.graph.configuration.access.AccessService;
import org.ntrloc.graph.configuration.access.category.ManualCategoryAssignmentService;
import org.ntrloc.graph.configuration.access.role.RoleService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.ntrloc.graph.AbstractIntegrationTest;
import org.ntrloc.graph.TestRoles;
import org.ntrloc.graph.configuration.access.role.Role;
import org.ntrloc.graph.inventory.item.mutation.CoordinatorTestDomainInitializer;
import org.ntrloc.graph.inventory.item.mutation.LedgerRegisterCoordinator;
import org.ntrloc.graph.configuration.access.category.CategoryStore;
import org.ntrloc.graph.inventory.item.ledger.ItemCreateEntry;
import org.ntrloc.graph.inventory.item.RegisterStoreReader;
import org.ntrloc.graph.security.identity.principal.NtrlocPrincipal;
import org.ntrloc.graph.security.identity.principal.TestPrincipals;
import org.ntrloc.graph.security.identity.user.UserStore;
import org.ntrloc.graph.configuration.access.group.UserGroupStore;
import org.springframework.beans.factory.annotation.Autowired;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

// End-to-end: a viewer role over a category, the category on a real item, and a user's grants
// (UserGrantsView.mayReadItem) reflect it -- and unassigning the role or removing the category from the item
// independently removes access. Link visibility is applied in RegisterStore's link query, covered by
// InstanceReadFilteringIntegrationTest.
class UserGrantsViewItemReadIntegrationTest extends AbstractIntegrationTest {

    @Autowired
    private AccessService accessService;

    @Autowired
    private RegisterStoreReader registerStore;

    @Autowired
    private TestRoles roles;

    @Autowired
    private RoleService roleService;

    @Autowired
    private CategoryStore categoryStore;

    @Autowired
    private ManualCategoryAssignmentService categoryAssignmentService;

    @Autowired
    private UserStore userStore;

    @Autowired
    private UserGroupStore userGroupStore;

    @Autowired
    private LedgerRegisterCoordinator coordinator;

    @Autowired
    private CoordinatorTestDomainInitializer fixture;

    /**
     * Not static/final: needs a real, backed security_user row now that ledger_entry.created_by (Part E) has a NOT NULL
     * FK to security_user.id -- created fresh per test in setUp() via the already-autowired userStore, which a static
     * initializer can't reach.
     */
    private NtrlocPrincipal actor;

    @BeforeEach
    void setUpActor() {
        var user = userStore.createUser("Permission Test Actor", "pisr-actor-" + UUID.randomUUID() + "@example.com", true);
        actor = TestPrincipals.of(user.id(), user.displayName(), user.email(), Set.of(), true);
    }

    private UUID createItem() {
        UUID itemId = UUID.randomUUID();
        UUID txn = UUID.randomUUID();
        coordinator.prepare(List.of(new ItemCreateEntry(itemId, fixture.productTypeId(), Map.of(fixture.namePropertyId(), "Widget"), Map.of(), Set.of())), txn, actor.id(), OffsetDateTime.now());
        coordinator.commit(txn, UUID.randomUUID());
        return itemId;
    }

    private UUID createCategory() {
        return categoryStore.createCategory("pisr-" + UUID.randomUUID(), "d", "ITEM_TYPE", fixture.productTypeId()).id();
    }

    private Role grantItemRead(UUID categoryId, String principalType, UUID principalId) {
        return roles.viewer(fixture.productTypeId()).categories(categoryId).grantTo(principalType, principalId);
    }

    private boolean canRead(NtrlocPrincipal user, UUID itemId) {
        return accessService.getUserGrants(user).mayReadItem(() -> registerStore.getCategoryIdsForItem(itemId));
    }

    private NtrlocPrincipal principal(UUID id, String email, Set<UUID> groupIds, boolean isAdmin) {
        return TestPrincipals.of(id, email, email, groupIds, isAdmin);
    }

    @Test
    void itemWithNoCategory_isUnreadableForNonAdmin() {
        UUID itemId = createItem();
        var user = userStore.createUser("User", "pisr-" + UUID.randomUUID() + "@example.com", false);

        assertThat(canRead(principal(user.id(), user.email(), Set.of(), false), itemId)).isFalse();
    }

    @Test
    void itemWithNoCategory_isReadableForAdmin() {
        UUID itemId = createItem();

        assertThat(canRead(principal(UUID.randomUUID(), "root", Set.of(), true), itemId)).isTrue();
    }

    @Test
    void itemWithUserGroupGrantedCategory_isReadableForUserGroupMemberOnly() {
        UUID itemId = createItem();
        UUID category = createCategory();
        categoryAssignmentService.addItemCategory(itemId, category, actor, "test reason");
        var group = userGroupStore.createUserGroup("pisr-" + UUID.randomUUID());
        grantItemRead(category, "USER_GROUP", group.id());

        var member = userStore.createUser("Member", "pisr-" + UUID.randomUUID() + "@example.com", false);
        var nonMember = userStore.createUser("NonMember", "pisr-" + UUID.randomUUID() + "@example.com", false);

        assertThat(canRead(principal(member.id(), member.email(), Set.of(group.id()), false), itemId)).isTrue();
        assertThat(canRead(principal(nonMember.id(), nonMember.email(), Set.of(), false), itemId)).isFalse();
    }

    @Test
    void itemWithUserDirectGrantedCategory_isReadableForThatUserOnly() {
        UUID itemId = createItem();
        UUID category = createCategory();
        categoryAssignmentService.addItemCategory(itemId, category, actor, "test reason");
        var grantedUser = userStore.createUser("Granted", "pisr-" + UUID.randomUUID() + "@example.com", false);
        var otherUser = userStore.createUser("Other", "pisr-" + UUID.randomUUID() + "@example.com", false);
        grantItemRead(category, "USER", grantedUser.id());

        assertThat(canRead(principal(grantedUser.id(), grantedUser.email(), Set.of(), false), itemId)).isTrue();
        assertThat(canRead(principal(otherUser.id(), otherUser.email(), Set.of(), false), itemId)).isFalse();
    }

    @Test
    void unassigningTheRole_removesReadAccess() {
        UUID itemId = createItem();
        UUID category = createCategory();
        categoryAssignmentService.addItemCategory(itemId, category, actor, "test reason");
        var user = userStore.createUser("User", "pisr-" + UUID.randomUUID() + "@example.com", false);
        Role role = grantItemRead(category, "USER", user.id());
        var userPrincipal = principal(user.id(), user.email(), Set.of(), false);
        assertThat(canRead(userPrincipal, itemId)).isTrue();

        roleService.unassign(role.id(), "USER", user.id());

        assertThat(canRead(userPrincipal, itemId)).isFalse();
    }

    @Test
    void removingCategoryFromItem_removesReadAccessEvenThoughTheRoleStillHoldsIt() {
        UUID itemId = createItem();
        UUID category = createCategory();
        categoryAssignmentService.addItemCategory(itemId, category, actor, "test reason");
        var user = userStore.createUser("User", "pisr-" + UUID.randomUUID() + "@example.com", false);
        grantItemRead(category, "USER", user.id());
        var userPrincipal = principal(user.id(), user.email(), Set.of(), false);
        assertThat(canRead(userPrincipal, itemId)).isTrue();

        categoryAssignmentService.removeItemCategory(itemId, category, actor, "test reason");

        assertThat(canRead(userPrincipal, itemId)).isFalse();
    }
}

/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package org.ntrloc.graph.configuration.access.grant;

import org.ntrloc.graph.configuration.access.role.RoleService;
import org.junit.jupiter.api.Test;
import org.ntrloc.graph.AbstractIntegrationTest;
import org.ntrloc.graph.TestRoles;
import org.ntrloc.graph.inventory.item.mutation.CoordinatorTestDomainInitializer;
import org.ntrloc.graph.configuration.access.role.Role;
import org.ntrloc.graph.configuration.access.group.UserGroupStore;
import org.ntrloc.graph.security.identity.user.UserStore;
import org.springframework.beans.factory.annotation.Autowired;

import java.util.Map;
import java.util.Set;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

// GrantStore answers grant lookups from an in-memory GrantsView, rebuilt after every change to the grants
// compiled from roles. Each test changes a role or its holders and reads the result in the same method,
// proving a lookup is never stale relative to a change that just happened -- the property the rest of the
// category/permission suite depends on.
class GrantStoreLookupIntegrationTest extends AbstractIntegrationTest {

    @Autowired
    private GrantStoreReader grants;

    @Autowired
    private TestRoles roles;

    @Autowired
    private RoleService roleService;

    @Autowired
    private UserStore userStore;

    @Autowired
    private UserGroupStore userGroupStore;

    @Autowired
    private CoordinatorTestDomainInitializer fixture;

    private UUID category() {
        return roles.category(fixture.productTypeId());
    }

    private UUID user() {
        return userStore.createUser("User", "acm-" + UUID.randomUUID() + "@example.com", false).id();
    }

    @Test
    void itemReadCategories_comeFromTheUsersRolesAndTheirGroups() {
        UUID direct = category();
        UUID viaGroup = category();
        UUID uncovered = category();
        UUID user = user();
        UUID group = userGroupStore.createUserGroup("acm-" + UUID.randomUUID()).id();

        roles.viewer(fixture.productTypeId()).categories(direct).grantToUser(user);
        roles.viewer(fixture.productTypeId()).categories(viaGroup).grantToGroup(group);

        Set<UUID> granted = grants.getGrantedItemReadCategoryIds(user, Set.of(group));
        assertThat(granted).contains(direct, viaGroup).doesNotContain(uncovered);
    }

    @Test
    void propertyAndLinkListReads_areScopedToWhatTheRoleIncludes() {
        UUID category = category();
        UUID user = user();

        roles.viewer(fixture.productTypeId()).categories(category).properties(fixture.namePropertyId(), fixture.colorPropertyId())
                .link(fixture.productPerspectiveId(), false, false).grantToUser(user);

        Map<UUID, Set<UUID>> properties = grants.getPropertyReadGrantsByCategory(user, Set.of());
        assertThat(properties.get(category)).containsExactlyInAnyOrder(fixture.namePropertyId(), fixture.colorPropertyId());
        assertThat(grants.getLinkPerspectiveReadGrantsByCategory(user, Set.of()).get(category)).containsExactly(fixture.productPerspectiveId());
    }

    @Test
    void assigningARole_isVisibleImmediately_noRestartNeeded() {
        UUID category = category();
        UUID user = user();
        Role role = roles.viewer(fixture.productTypeId()).categories(category).create();
        assertThat(grants.getGrantedItemReadCategoryIds(user, Set.of())).doesNotContain(category);

        roleService.assign(role.id(), "USER", user);

        assertThat(grants.getGrantedItemReadCategoryIds(user, Set.of())).contains(category);
    }

    @Test
    void takingACategoryOutOfARole_takesEffectImmediately() {
        UUID category = category();
        UUID kept = category();
        UUID user = user();
        Role role = roles.viewer(fixture.productTypeId()).categories(category, kept).grantToUser(user);
        assertThat(grants.getGrantedItemReadCategoryIds(user, Set.of())).contains(category);

        roleService.updateRole(new Role(role.id(), role.itemTypeId(), role.name(), role.description(), role.kind(), role.canDelete(),
                Set.of(kept), role.properties(), role.links(), role.transitionIds(), role.stateMachineStartIds()));

        assertThat(grants.getGrantedItemReadCategoryIds(user, Set.of())).contains(kept).doesNotContain(category);
    }

    @Test
    void unassigningARole_takesEffectImmediately() {
        UUID category = category();
        UUID user = user();
        Role role = roles.viewer(fixture.productTypeId()).categories(category).grantToUser(user);
        assertThat(grants.getGrantedItemReadCategoryIds(user, Set.of())).contains(category);

        roleService.unassign(role.id(), "USER", user);

        assertThat(grants.getGrantedItemReadCategoryIds(user, Set.of())).doesNotContain(category);
    }

    // Any role makes its type visible; a creator role also allows creating items of it.
    @Test
    void typeVisibilityAndCreate_followTheRolesHeld() {
        UUID user = user();
        assertThat(grants.hasItemTypeGrant(user, Set.of(), fixture.productTypeId(), GrantStoreReader.ITEM_TYPE_READ)).isFalse();

        roles.typeVisibleTo(fixture.productTypeId(), "USER", user);
        assertThat(grants.hasItemTypeGrant(user, Set.of(), fixture.productTypeId(), GrantStoreReader.ITEM_TYPE_READ)).isTrue();
        assertThat(grants.hasItemTypeGrant(user, Set.of(), fixture.productTypeId(), GrantStoreReader.ITEM_TYPE_CREATE)).isFalse();

        roles.creator(fixture.productTypeId()).grantToUser(user);
        assertThat(grants.getGrantedItemTypeIds(user, Set.of(), GrantStoreReader.ITEM_TYPE_CREATE)).contains(fixture.productTypeId());
    }

    @Test
    void groupMembershipChangeAlone_needsNoRebuild_membershipResolvedAtReadTime() {
        UUID category = category();
        UUID group = userGroupStore.createUserGroup("acm-" + UUID.randomUUID()).id();
        roles.viewer(fixture.productTypeId()).categories(category).grantToGroup(group);

        // Joining the group happens strictly after the role was assigned -- nothing rebuilds the snapshot.
        // If this still resolves correctly, group membership is consulted at read time, not baked into
        // what's cached.
        UUID user = user();
        userGroupStore.addUserToUserGroup(user, group);

        assertThat(grants.getGrantedItemReadCategoryIds(user, Set.of(group))).contains(category);
    }
}

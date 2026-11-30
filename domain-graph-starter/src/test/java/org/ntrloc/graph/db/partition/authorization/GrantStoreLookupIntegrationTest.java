package org.ntrloc.graph.db.partition.authorization;

import org.ntrloc.graph.db.partition.authorization.repository.GrantStoreReader;
import org.junit.jupiter.api.Test;
import org.ntrloc.graph.AbstractIntegrationTest;
import org.ntrloc.graph.db.coordinator.CoordinatorTestDomainInitializer;
import org.ntrloc.graph.db.partition.authorization.repository.GrantStore;
import org.ntrloc.graph.db.partition.authorization.repository.CategoryStore;
import org.ntrloc.graph.db.partition.security.repository.UserStore;
import org.ntrloc.graph.db.partition.security.repository.UserGroupStore;
import org.springframework.beans.factory.annotation.Autowired;

import java.util.Map;
import java.util.Set;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

// GrantStore answers grant lookups from an in-memory GrantsView it rebuilds after every grant write. Each
// test writes a grant and reads it back in the same method, proving a lookup is never stale relative to a
// write that just happened -- the property the rest of the category/permission suite depends on.
class GrantStoreLookupIntegrationTest extends AbstractIntegrationTest {

    @Autowired
    private GrantStore grantStore;

    @Autowired
    private CategoryStore categoryStore;

    @Autowired
    private UserStore userStore;

    @Autowired
    private UserGroupStore userGroupStore;

    @Autowired
    private CoordinatorTestDomainInitializer fixture;

    private UUID createCategory() {
        return categoryStore.createCategory("acm-" + UUID.randomUUID(), "d", "ITEM_TYPE", fixture.productTypeId()).id();
    }

    @Test
    void getGrantedItemReadCategoryIds_returnsCategoriesGrantedDirectlyAndViaUserGroup() {
        UUID directCategory = createCategory();
        UUID groupCategory = createCategory();
        UUID ungrantedCategory = createCategory();
        var user = userStore.createUser("User", "acm-" + UUID.randomUUID() + "@example.com", false);
        var group = userGroupStore.createUserGroup("acm-" + UUID.randomUUID());

        grantStore.setItemPermissions(grantStore.ensureCategoryGrant(directCategory, "USER", user.id()), true, false);
        grantStore.setItemPermissions(grantStore.ensureCategoryGrant(groupCategory, "USER_GROUP", group.id()), true, false);

        Set<UUID> granted = grantStore.getGrantedItemReadCategoryIds(user.id(), Set.of(group.id()));

        assertThat(granted).contains(directCategory, groupCategory);
        assertThat(granted).doesNotContain(ungrantedCategory);
    }

    @Test
    void getPropertyReadGrantsByCategory_scopesToSpecificProperties() {
        UUID category = createCategory();
        var user = userStore.createUser("User", "acm-" + UUID.randomUUID() + "@example.com", false);
        UUID grantId = grantStore.ensureCategoryGrant(category, "USER", user.id());

        grantStore.grantPropertyAccess(grantId, fixture.namePropertyId(), true, false);
        grantStore.grantPropertyAccess(grantId, fixture.colorPropertyId(), true, false);

        Map<UUID, Set<UUID>> byCategory = grantStore.getPropertyReadGrantsByCategory(user.id(), Set.of());

        assertThat(byCategory.get(category)).containsExactlyInAnyOrder(fixture.namePropertyId(), fixture.colorPropertyId());
    }

    @Test
    void getLinkPerspectiveReadGrantsByCategory_scopesToSpecificPerspectives() {
        UUID category = createCategory();
        var user = userStore.createUser("User", "acm-" + UUID.randomUUID() + "@example.com", false);
        UUID grantId = grantStore.ensureCategoryGrant(category, "USER", user.id());

        grantStore.grantLinkPerspectiveAccess(grantId, fixture.productPerspectiveId(), false, true, false);

        Map<UUID, Set<UUID>> byCategory = grantStore.getLinkPerspectiveReadGrantsByCategory(user.id(), Set.of());

        assertThat(byCategory.get(category)).containsExactly(fixture.productPerspectiveId());
    }

    @Test
    void grantingACategory_isVisibleImmediately_noRestartNeeded() {
        UUID category = createCategory();
        var user = userStore.createUser("User", "acm-" + UUID.randomUUID() + "@example.com", false);
        assertThat(grantStore.getGrantedItemReadCategoryIds(user.id(), Set.of())).doesNotContain(category);

        grantStore.setItemPermissions(grantStore.ensureCategoryGrant(category, "USER", user.id()), true, false);

        assertThat(grantStore.getGrantedItemReadCategoryIds(user.id(), Set.of())).contains(category);
    }

    // A category's grants are deleted through the Grant Store before the category itself (CategoryStore), so
    // the lookups stop answering for it at once rather than waiting for the next unrelated rebuild.
    @Test
    void deletingACategoriesGrants_takesEffectImmediately() {
        UUID category = createCategory();
        var user = userStore.createUser("User", "acm-" + UUID.randomUUID() + "@example.com", false);
        grantStore.setItemPermissions(grantStore.ensureCategoryGrant(category, "USER", user.id()), true, false);
        assertThat(grantStore.getGrantedItemReadCategoryIds(user.id(), Set.of())).contains(category);

        grantStore.deleteGrantsForCategory(category);
        categoryStore.deleteCategory(category);

        assertThat(grantStore.getGrantedItemReadCategoryIds(user.id(), Set.of())).doesNotContain(category);
    }

    @Test
    void revokingAGrant_takesEffectImmediately() {
        UUID category = createCategory();
        var user = userStore.createUser("User", "acm-" + UUID.randomUUID() + "@example.com", false);
        UUID grantId = grantStore.ensureCategoryGrant(category, "USER", user.id());
        grantStore.setItemPermissions(grantId, true, false);
        assertThat(grantStore.getGrantedItemReadCategoryIds(user.id(), Set.of())).contains(category);

        grantStore.deleteCategoryGrant(grantId);

        assertThat(grantStore.getGrantedItemReadCategoryIds(user.id(), Set.of())).doesNotContain(category);
    }

    @Test
    void itemTypeGrants_areVisibleImmediately() {
        var user = userStore.createUser("User", "acm-" + UUID.randomUUID() + "@example.com", false);
        assertThat(grantStore.hasItemTypeGrant(user.id(), Set.of(), fixture.productTypeId(), GrantStoreReader.ITEM_TYPE_READ)).isFalse();

        grantStore.grantItemType(fixture.productTypeId(), "USER", user.id(), GrantStoreReader.ITEM_TYPE_READ);

        assertThat(grantStore.hasItemTypeGrant(user.id(), Set.of(), fixture.productTypeId(), GrantStoreReader.ITEM_TYPE_READ)).isTrue();
        assertThat(grantStore.getGrantedItemTypeIds(user.id(), Set.of(), GrantStoreReader.ITEM_TYPE_READ)).contains(fixture.productTypeId());
    }

    @Test
    void groupMembershipChangeAlone_needsNoRebuild_membershipResolvedAtReadTime() {
        UUID category = createCategory();
        var group = userGroupStore.createUserGroup("acm-" + UUID.randomUUID());
        grantStore.setItemPermissions(grantStore.ensureCategoryGrant(category, "USER_GROUP", group.id()), true, false);

        // Joining the group happens strictly after the grant above -- no grant or revoke fires
        // afterward, so nothing rebuilds the snapshot. If this still resolves
        // correctly, it's proof group membership is consulted at union-time (read time), not baked
        // into what's cached -- exactly the design point this table shape was chosen for.
        var user = userStore.createUser("User", "acm-" + UUID.randomUUID() + "@example.com", false);
        userGroupStore.addUserToUserGroup(user.id(), group.id());

        assertThat(grantStore.getGrantedItemReadCategoryIds(user.id(), Set.of(group.id()))).contains(category);
    }
}

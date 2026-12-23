/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package org.ntrloc.graph.inventory.item.projection;

import org.ntrloc.graph.inventory.item.projection.lang.CollectionProjectionSpec;
import org.ntrloc.graph.inventory.item.projection.lang.ItemProjectionSpec;
import org.ntrloc.graph.inventory.item.projection.lang.LinkProjectionSpec;
import org.ntrloc.graph.inventory.item.projection.lang.ProjectionResult;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.ntrloc.graph.AbstractIntegrationTest;
import org.ntrloc.graph.TestRoles;
import org.ntrloc.graph.inventory.item.mutation.CoordinatorTestDomainInitializer;
import org.ntrloc.graph.inventory.item.mutation.LedgerRegisterCoordinator;
import org.ntrloc.graph.configuration.access.group.DefaultUserGroupInitializer;
import org.ntrloc.graph.configuration.access.category.ManualCategoryAssignmentService;
import org.ntrloc.graph.configuration.access.grant.GrantStore;
import org.ntrloc.graph.configuration.access.category.CategoryStore;
import org.ntrloc.graph.inventory.item.ledger.ItemCreateEntry;
import org.ntrloc.graph.inventory.item.ledger.ItemLinkCreateEntry;
import org.ntrloc.graph.inventory.item.ledger.ItemLinkEndpoint;
import org.ntrloc.graph.security.identity.principal.NtrlocPrincipal;
import org.ntrloc.graph.security.identity.principal.TestPrincipals;
import org.ntrloc.graph.security.identity.user.UserStore;
import org.ntrloc.graph.configuration.access.group.UserGroupStore;
import org.ntrloc.graph.inventory.lang.Operator;
import org.ntrloc.graph.inventory.lang.PropertyValuePredicate;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.web.server.ResponseStatusException;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

// Slice B: the item/link existence semi-joins wired into RegisterStore's actual query
// paths (project/projectAcrossTypes, projectOne, and the link query in RegisterStore), driven through
// ItemReadService exactly the way the real HTTP endpoints do. Every non-admin fixture user can see the
// fixture types (through roles that read no items) -- so every test here is isolating the
// *instance*-level category gate specifically, not type-level visibility.
class InstanceReadFilteringIntegrationTest extends AbstractIntegrationTest {

    @Autowired
    private ItemReadService itemReadService;

    @Autowired
    private LedgerRegisterCoordinator coordinator;

    @Autowired
    private CoordinatorTestDomainInitializer fixture;

    @Autowired
    private ManualCategoryAssignmentService categoryAssignmentService;

    @Autowired
    private GrantStore grantStore;

    @Autowired
    private TestRoles roles;

    @Autowired
    private org.ntrloc.graph.inventory.item.RegisterStoreReader registerReader;

    @Autowired
    private CategoryStore categoryStore;

    @Autowired
    private UserStore userStore;

    @Autowired
    private UserGroupStore userGroupStore;

    @Autowired
    private DefaultUserGroupInitializer defaultUserGroupInitializer;

    // Not static/final: needs a real, backed security_user row now that ledger_entry.created_by
    // (Part E) has a NOT NULL FK to security_user.id -- created fresh per test in setUp() via the
    // already-autowired userStore, which a static initializer can't reach.
    private NtrlocPrincipal ADMIN;

    @BeforeEach
    void setUpAdmin() {
        var user = userStore.createUser("Root", "irf-root-" + UUID.randomUUID() + "@example.com", true);
        ADMIN = TestPrincipals.of(user.id(), user.displayName(), user.email(), Set.of(), true);
    }

    private UUID createItem(UUID itemTypeId, UUID propertyId, Object value) {
        UUID itemId = UUID.randomUUID();
        UUID txn = UUID.randomUUID();
        coordinator.prepare(List.of(new ItemCreateEntry(itemId, itemTypeId, Map.of(propertyId, value), Map.of(), Set.of())), txn, ADMIN.id(), OffsetDateTime.now());
        coordinator.commit(txn, UUID.randomUUID());
        return itemId;
    }

    private UUID createProduct() {
        return createItem(fixture.productTypeId(), fixture.namePropertyId(), "Widget");
    }

    private UUID createContributor() {
        return createItem(fixture.contributorTypeId(), fixture.contributorNamePropertyId(), "Ada");
    }

    private UUID createLink(UUID productId, UUID contributorId) {
        UUID linkId = UUID.randomUUID();
        UUID txn = UUID.randomUUID();
        coordinator.prepare(List.of(new ItemLinkCreateEntry(linkId, fixture.linkTypeId(),
                new ItemLinkEndpoint(fixture.productPerspectiveId(), productId),
                new ItemLinkEndpoint(fixture.contributorPerspectiveId(), contributorId),
                Map.of())), txn, ADMIN.id(), OffsetDateTime.now());
        coordinator.commit(txn, UUID.randomUUID());
        return linkId;
    }

    private NtrlocPrincipal newUserInEveryoneUserGroup() {
        var user = userStore.createUser("Restricted", "irf-" + UUID.randomUUID() + "@example.com", false);
        UUID everyoneUserGroupId = defaultUserGroupInitializer.getDefaultUserGroupId();
        userGroupStore.addUserToUserGroup(user.id(), everyoneUserGroupId);
        // groupIds is carried directly on the principal, not re-resolved from the DB per check --
        // must match the membership just added above or every type-level (and instance-level
        // group-granted) check below fails as if the user were in no groups at all.
        // The types are visible to them (through roles that read no items); which items they read is each test's.
        roles.typeVisibleTo(fixture.productTypeId(), "USER", user.id());
        roles.typeVisibleTo(fixture.contributorTypeId(), "USER", user.id());
        return TestPrincipals.of(user.id(), user.displayName(), user.email(), Set.of(everyoneUserGroupId), false);
    }

    // A viewer role over a category on this item.
    private void grantItemRead(UUID itemId, NtrlocPrincipal principal) {
        UUID typeId = registerReader.findItemTypeId(itemId).orElseThrow();
        var category = categoryStore.createCategory("irf-" + UUID.randomUUID(), "test fixture", "ITEM_TYPE", typeId);
        categoryAssignmentService.addItemCategory(itemId, category.id(), ADMIN, "test reason");
        roles.viewer(typeId).categories(category.id()).grantToUser(principal.id());
    }

    // link:read is anchored to the *source* item's own category via a specific perspective now
    // (categories only ever apply to items, never links -- see
    // docs/ntrloc-marker-admin-ui-design-notes.md), so this grants a category on sourceItemId itself,
    // with a link-perspective grant for the perspective the link is being traversed through.
    private void grantLinkRead(UUID sourceItemId, UUID perspectiveId, NtrlocPrincipal principal) {
        var category = categoryStore.createCategory("irf-" + UUID.randomUUID(), "test fixture", "ITEM_TYPE", fixture.productTypeId());
        categoryAssignmentService.addItemCategory(sourceItemId, category.id(), ADMIN, "test reason");
        roles.viewer(fixture.productTypeId()).categories(category.id()).link(perspectiveId, false, false).grantToUser(principal.id());
    }

    // --- Collection projection ---

    @Test
    void collectionProjection_itemWithNoCategory_isExcludedForNonAdmin() {
        createProduct(); // no category assigned
        var principal = newUserInEveryoneUserGroup();

        var result = itemReadService.project(new CollectionProjectionSpec("CoordinatorTestProduct", null, null), "http://binary", principal);

        assertThat(result.items()).isEmpty();
        assertThat(result.totalCount()).isZero();
    }

    @Test
    void collectionProjection_itemWithGrantedCategory_isIncluded() {
        UUID productId = createProduct();
        var principal = newUserInEveryoneUserGroup();
        grantItemRead(productId, principal);

        var result = itemReadService.project(new CollectionProjectionSpec("CoordinatorTestProduct", null, null), "http://binary", principal);

        assertThat(result.items()).extracting(i -> i.itemId()).contains(productId);
    }

    @Test
    void collectionProjection_mixedVisibility_onlyGrantedItemsReturned_andTotalCountReflectsTheFilter() {
        UUID visible = createProduct();
        createProduct(); // stays ungranted
        var principal = newUserInEveryoneUserGroup();
        grantItemRead(visible, principal);

        var result = itemReadService.project(new CollectionProjectionSpec("CoordinatorTestProduct", null, null), "http://binary", principal);

        assertThat(result.items()).extracting(i -> i.itemId()).containsExactly(visible);
        assertThat(result.totalCount()).isEqualTo(1L);
    }

    @Test
    void collectionProjection_adminSeesUnmarkedItems() {
        String name = "Widget-" + UUID.randomUUID();
        UUID productId = createItem(fixture.productTypeId(), fixture.namePropertyId(), name);

        // Filtered to this item: an admin sees every product other test classes have created in
        // the shared database, so an unfiltered query's default first page may not include it.
        var result = itemReadService.project(new CollectionProjectionSpec("CoordinatorTestProduct", null, null,
                new PropertyValuePredicate("name", Operator.EQUALS, name)), "http://binary", ADMIN);

        assertThat(result.items()).extracting(i -> i.itemId()).contains(productId);
    }

    // --- Collection projection, narrowed to categories ---

    @Test
    void collectionProjection_askingForACategory_returnsOnlyReadableItemsInIt() {
        UUID trade = createProduct();
        UUID education = createProduct();
        UUID hidden = createProduct();
        var principal = newUserInEveryoneUserGroup();
        String tradeName = inNewCategory(trade);
        String educationName = inNewCategory(education);
        inNewCategory(hidden, tradeName + "-unread");
        readCategoriesOf(trade, principal);
        readCategoriesOf(education, principal);

        assertThat(inCategories(principal, tradeName).items()).extracting(i -> i.itemId()).containsExactly(trade);
        assertThat(inCategories(principal, tradeName, educationName).items()).extracting(i -> i.itemId())
                .containsExactlyInAnyOrder(trade, education);
        assertThat(inCategories(principal, tradeName + "-unread").items()).isEmpty();
        assertThat(inCategories(principal, "no such category").items()).isEmpty();
    }

    @Test
    void collectionProjection_askingForACategory_narrowsAnAdminsResultsToo() {
        UUID trade = createProduct();
        createProduct();
        String tradeName = inNewCategory(trade);

        assertThat(inCategories(ADMIN, tradeName).items()).extracting(i -> i.itemId()).containsExactly(trade);
    }

    private ProjectionResult inCategories(NtrlocPrincipal principal, String... names) {
        return itemReadService.project(new CollectionProjectionSpec("CoordinatorTestProduct", null, null, null, null, null, null, null,
                null, null, null, null, null, null, List.of(names)), "http://binary", principal);
    }

    private String inNewCategory(UUID itemId) {
        return inNewCategory(itemId, "irf-" + UUID.randomUUID());
    }

    private String inNewCategory(UUID itemId, String name) {
        UUID typeId = registerReader.findItemTypeId(itemId).orElseThrow();
        var category = categoryStore.createCategory(name, "test fixture", "ITEM_TYPE", typeId);
        categoryAssignmentService.addItemCategory(itemId, category.id(), ADMIN, "test reason");
        return name;
    }

    // A viewer role over the item's categories.
    private void readCategoriesOf(UUID itemId, NtrlocPrincipal principal) {
        UUID typeId = registerReader.findItemTypeId(itemId).orElseThrow();
        Set<UUID> categoryIds = registerReader.getCategoryIdsForItem(itemId);
        roles.viewer(typeId).categories(categoryIds.toArray(UUID[]::new)).grantToUser(principal.id());
    }

    // --- Single item projection ---

    @Test
    void singleItemProjection_itemWithNoCategory_throwsNotFound() {
        UUID productId = createProduct();
        var principal = newUserInEveryoneUserGroup();

        // project() throws rather than returning Optional.empty() on a permission denial (matching
        // requireReadAccess's existing type-level behavior) -- Optional.empty() is reserved for a
        // genuinely nonexistent item, a distinct case ItemReadService already handles earlier.
        assertThatThrownBy(() ->
                        itemReadService.project(new ItemProjectionSpec("CoordinatorTestProduct", productId), "http://binary", principal))
                .isInstanceOf(ResponseStatusException.class)
                .hasMessageContaining("404");
    }

    // Covers requireReadAccess's own type-level gate (ItemReadService) on the
    // single-item projection path specifically -- AuthorizationEndpointsIntegrationTest already
    // covers this same gate on the *collection* path, and the test above covers this path's
    // separate *instance*-category gate, but nothing yet proved the type-level gate also fires here
    // (newUserInEveryoneUserGroup's own fixture user always has type-level read, by design, so it
    // can't exercise this). A user never added to "everyone" at all has zero item-type:read.
    @Test
    void singleItemProjection_typeNotGrantedAtAll_throwsNotFound() {
        UUID productId = createProduct();
        var user = userStore.createUser("Restricted", "irf-" + UUID.randomUUID() + "@example.com", false);
        var principal = TestPrincipals.of(user.id(), user.displayName(), user.email(), Set.of(), false);

        assertThatThrownBy(() ->
                        itemReadService.project(new ItemProjectionSpec("CoordinatorTestProduct", productId), "http://binary", principal))
                .isInstanceOf(ResponseStatusException.class)
                .hasMessageContaining("404");
    }

    @Test
    void singleItemProjection_itemWithGrantedCategory_returnsIt() {
        UUID productId = createProduct();
        var principal = newUserInEveryoneUserGroup();
        grantItemRead(productId, principal);

        var result = itemReadService.project(new ItemProjectionSpec("CoordinatorTestProduct", productId), "http://binary", principal);

        assertThat(result).isPresent();
        assertThat(result.get().itemId()).isEqualTo(productId);
    }

    // --- Link filtering (RegisterStore's link query) ---

    @Test
    void linkFiltering_targetWithoutItemRead_linkIsExcluded() {
        UUID productId = createProduct();
        UUID contributorId = createContributor(); // never marked
        createLink(productId, contributorId);
        var principal = newUserInEveryoneUserGroup();
        grantItemRead(productId, principal);

        var result = itemReadService.project(
                new ItemProjectionSpec("CoordinatorTestProduct", productId, Map.of("products", new LinkProjectionSpec(null))),
                "http://binary", principal);

        assertThat(result).isPresent();
        assertThat(result.get().links().values().stream().flatMap(List::stream)).isEmpty();
    }

    // Naming "products" explicitly is allowed without link:read; the unreadable link is left out,
    // exactly as in the default (links == null) case below. An error would reveal that it exists.
    @Test
    void linkFiltering_explicitlyRequestedPerspectiveWithoutLinkRead_returnsNoLinks() {
        UUID productId = createProduct();
        UUID contributorId = createContributor();
        createLink(productId, contributorId);
        var principal = newUserInEveryoneUserGroup();
        grantItemRead(productId, principal);
        grantItemRead(contributorId, principal);
        // Deliberately no grantLinkRead(...) -- link:read is a separate, still-required condition.

        var item = itemReadService.project(
                new ItemProjectionSpec("CoordinatorTestProduct", productId, Map.of("products", new LinkProjectionSpec(null))),
                "http://binary", principal).orElseThrow();

        assertThat(item.links().getOrDefault("products", List.of())).isEmpty();
    }

    // The default (links == null, "every direct link, one hop") is silent on a denial too.
    @Test
    void linkFiltering_defaultLinksWithoutLinkRead_isExcludedEvenWhenBothEndpointsAreVisible() {
        UUID productId = createProduct();
        UUID contributorId = createContributor();
        createLink(productId, contributorId);
        var principal = newUserInEveryoneUserGroup();
        grantItemRead(productId, principal);
        grantItemRead(contributorId, principal);
        // Deliberately no grantLinkRead(...) -- link:read is a separate, still-required condition.

        var result = itemReadService.project(
                new ItemProjectionSpec("CoordinatorTestProduct", productId), "http://binary", principal);

        assertThat(result.get().links().values().stream().flatMap(List::stream)).isEmpty();
    }

    @Test
    void linkFiltering_allThreeConditionsSatisfied_linkIsIncluded() {
        UUID productId = createProduct();
        UUID contributorId = createContributor();
        createLink(productId, contributorId);
        var principal = newUserInEveryoneUserGroup();
        grantItemRead(productId, principal);
        grantItemRead(contributorId, principal);
        grantLinkRead(productId, fixture.productPerspectiveId(), principal);

        var result = itemReadService.project(
                new ItemProjectionSpec("CoordinatorTestProduct", productId, Map.of("products", new LinkProjectionSpec(null))),
                "http://binary", principal);

        assertThat(result.get().links().values().stream().flatMap(List::stream))
                .anyMatch(link -> link.item().itemId().equals(contributorId));
    }

    @Test
    void linkFiltering_adminSeesUnmarkedLinksAndTargets() {
        UUID productId = createProduct();
        UUID contributorId = createContributor();
        createLink(productId, contributorId);

        var result = itemReadService.project(
                new ItemProjectionSpec("CoordinatorTestProduct", productId, Map.of("products", new LinkProjectionSpec(null))),
                "http://binary", ADMIN);

        assertThat(result.get().links().values().stream().flatMap(List::stream))
                .anyMatch(link -> link.item().itemId().equals(contributorId));
    }
}

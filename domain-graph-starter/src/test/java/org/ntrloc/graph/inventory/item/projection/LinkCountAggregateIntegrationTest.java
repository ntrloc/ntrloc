/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package org.ntrloc.graph.inventory.item.projection;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.ntrloc.graph.AbstractIntegrationTest;
import org.ntrloc.graph.TestRoles;
import org.ntrloc.graph.configuration.access.category.CategoryStore;
import org.ntrloc.graph.configuration.access.category.ManualCategoryAssignmentService;
import org.ntrloc.graph.configuration.access.group.DefaultUserGroupInitializer;
import org.ntrloc.graph.configuration.access.group.UserGroupStore;
import org.ntrloc.graph.inventory.item.RegisterStoreReader;
import org.ntrloc.graph.inventory.item.ledger.ItemCreateEntry;
import org.ntrloc.graph.inventory.item.ledger.ItemLinkCreateEntry;
import org.ntrloc.graph.inventory.item.ledger.ItemLinkEndpoint;
import org.ntrloc.graph.inventory.item.mutation.CoordinatorTestDomainInitializer;
import org.ntrloc.graph.inventory.item.mutation.LedgerRegisterCoordinator;
import org.ntrloc.graph.inventory.item.projection.lang.AggregateSpec;
import org.ntrloc.graph.inventory.item.projection.lang.GroupedLinkCountSpec;
import org.ntrloc.graph.inventory.item.projection.lang.ItemProjectionSpec;
import org.ntrloc.graph.inventory.item.projection.lang.ProjectedItem;
import org.ntrloc.graph.security.identity.principal.NtrlocPrincipal;
import org.ntrloc.graph.security.identity.principal.TestPrincipals;
import org.ntrloc.graph.security.identity.user.UserStore;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.test.web.reactive.server.WebTestClient;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * A single item's links counted by name (GROUPED_LINK_COUNT), without reading the links themselves: the same links a
 * projection of them would return, so only the ones the caller may see.
 */
class LinkCountAggregateIntegrationTest extends AbstractIntegrationTest {

    private static final String PRODUCT = "CoordinatorTestProduct";
    private static final Map<String, AggregateSpec> LINK_COUNTS = Map.of("linkCounts", new GroupedLinkCountSpec());

    @Autowired private ItemReadService itemReadService;
    @Autowired private LedgerRegisterCoordinator coordinator;
    @Autowired private CoordinatorTestDomainInitializer fixture;
    @Autowired private ManualCategoryAssignmentService categoryAssignmentService;
    @Autowired private TestRoles roles;
    @Autowired private RegisterStoreReader registerReader;
    @Autowired private CategoryStore categoryStore;
    @Autowired private UserStore userStore;
    @Autowired private UserGroupStore userGroupStore;
    @Autowired private DefaultUserGroupInitializer defaultUserGroupInitializer;
    @Autowired private WebTestClient webTestClient;

    private NtrlocPrincipal admin;

    @BeforeEach
    void setUpAdmin() {
        var user = userStore.createUser("Root", "lca-root-" + UUID.randomUUID() + "@example.com", true);
        admin = TestPrincipals.of(user.id(), user.displayName(), user.email(), Set.of(), true);
    }

    @Test
    void anAdminGetsEachLinksCount_withoutTheLinks() {
        UUID product = createProduct();
        linkTo(product, createContributor(), createContributor(), createContributor());

        ProjectedItem item = project(product, admin);

        assertThat(item.aggregates()).isEqualTo(Map.of("linkCounts", Map.of("products", 3)));
        assertThat(item.links()).isEmpty();
    }

    @Test
    void anItemWithNoLinks_hasNoCounts() {
        ProjectedItem item = project(createProduct(), admin);

        assertThat(item.aggregates()).isEqualTo(Map.of("linkCounts", Map.of()));
    }

    @Test
    void aUserCountsOnlyTheLinksTheyMaySee() {
        UUID product = createProduct();
        UUID readable = createContributor();
        UUID alsoReadable = createContributor();
        UUID hidden = createContributor();
        linkTo(product, readable, alsoReadable, hidden);
        var user = newUser();
        grantItemRead(product, user);
        grantItemRead(readable, user);
        grantItemRead(alsoReadable, user);
        grantLinkRead(product, user);

        ProjectedItem item = project(product, user);

        assertThat(item.aggregates()).isEqualTo(Map.of("linkCounts", Map.of("products", 2)));
    }

    @Test
    void aUserWhoMayNotReadTheLink_countsNone() {
        UUID product = createProduct();
        UUID contributor = createContributor();
        linkTo(product, contributor);
        var user = newUser();
        grantItemRead(product, user);
        grantItemRead(contributor, user);

        ProjectedItem item = project(product, user);

        assertThat(item.aggregates()).isEqualTo(Map.of("linkCounts", Map.of()));
    }

    @Test
    void withNoAggregatesAskedFor_thereAreNone() {
        UUID product = createProduct();

        ProjectedItem item = itemReadService.project(new ItemProjectionSpec(PRODUCT, product), "http://binary", admin).orElseThrow();

        assertThat(item.aggregates()).isNull();
    }

    @Test
    void overHttp_theCountsComeBackUnderTheirName() {
        UUID product = createProduct();
        linkTo(product, createContributor(), createContributor());

        webTestClient.post().uri("/api/projection/item")
                .header(HttpHeaders.AUTHORIZATION, bearerTokenFor(admin.email()))
                .contentType(MediaType.APPLICATION_JSON)
                .bodyValue(Map.of("itemTypeName", PRODUCT, "itemId", product, "links", Map.of(),
                        "aggregates", Map.of("linkCounts", Map.of("type", "GROUPED_LINK_COUNT"))))
                .exchange()
                .expectStatus().isOk()
                .expectBody()
                .jsonPath("$.aggregates.linkCounts.products").isEqualTo(2);
    }

    @Test
    void anArgumentTheTypeDoesntTake_isRefused() {
        UUID product = createProduct();

        webTestClient.post().uri("/api/projection/item")
                .header(HttpHeaders.AUTHORIZATION, bearerTokenFor(admin.email()))
                .contentType(MediaType.APPLICATION_JSON)
                .bodyValue(Map.of("itemTypeName", PRODUCT, "itemId", product,
                        "aggregates", Map.of("linkCounts", Map.of("type", "GROUPED_LINK_COUNT", "link", "products"))))
                .exchange()
                .expectStatus().isBadRequest();
    }

    @Test
    void anUnknownAggregateType_isRefused() {
        UUID product = createProduct();

        webTestClient.post().uri("/api/projection/item")
                .header(HttpHeaders.AUTHORIZATION, bearerTokenFor(admin.email()))
                .contentType(MediaType.APPLICATION_JSON)
                .bodyValue(Map.of("itemTypeName", PRODUCT, "itemId", product,
                        "aggregates", Map.of("linkCounts", Map.of("type", "LINK_AVERAGE"))))
                .exchange()
                .expectStatus().isBadRequest();
    }

    private ProjectedItem project(UUID product, NtrlocPrincipal principal) {
        return itemReadService.project(new ItemProjectionSpec(PRODUCT, product, Map.of(), null, null, null, null, null, LINK_COUNTS),
                "http://binary", principal).orElseThrow();
    }

    private UUID createItem(UUID itemTypeId, UUID propertyId, Object value) {
        UUID itemId = UUID.randomUUID();
        UUID txn = UUID.randomUUID();
        coordinator.prepare(List.of(new ItemCreateEntry(itemId, itemTypeId, Map.of(propertyId, value), Map.of(), Set.of())), txn, admin.id(),
                OffsetDateTime.now());
        coordinator.commit(txn, UUID.randomUUID());
        return itemId;
    }

    private UUID createProduct() {
        return createItem(fixture.productTypeId(), fixture.namePropertyId(), "Widget");
    }

    private UUID createContributor() {
        return createItem(fixture.contributorTypeId(), fixture.contributorNamePropertyId(), "Ada");
    }

    private void linkTo(UUID product, UUID... contributors) {
        for (UUID contributor : contributors) {
            UUID txn = UUID.randomUUID();
            coordinator.prepare(List.of(new ItemLinkCreateEntry(UUID.randomUUID(), fixture.linkTypeId(),
                    new ItemLinkEndpoint(fixture.productPerspectiveId(), product),
                    new ItemLinkEndpoint(fixture.contributorPerspectiveId(), contributor),
                    Map.of())), txn, admin.id(), OffsetDateTime.now());
            coordinator.commit(txn, UUID.randomUUID());
        }
    }

    /** A user who can see both types, and no items until granted. */
    private NtrlocPrincipal newUser() {
        var user = userStore.createUser("Restricted", "lca-" + UUID.randomUUID() + "@example.com", false);
        UUID everyone = defaultUserGroupInitializer.getDefaultUserGroupId();
        userGroupStore.addUserToUserGroup(user.id(), everyone);
        roles.typeVisibleTo(fixture.productTypeId(), "USER", user.id());
        roles.typeVisibleTo(fixture.contributorTypeId(), "USER", user.id());
        return TestPrincipals.of(user.id(), user.displayName(), user.email(), Set.of(everyone), false);
    }

    private void grantItemRead(UUID itemId, NtrlocPrincipal principal) {
        UUID typeId = registerReader.findItemTypeId(itemId).orElseThrow();
        var category = categoryStore.createCategory("lca-" + UUID.randomUUID(), "test fixture", "ITEM_TYPE", typeId);
        categoryAssignmentService.addItemCategory(itemId, category.id(), admin, "test reason");
        roles.viewer(typeId).categories(category.id()).grantToUser(principal.id());
    }

    /** link:read through the product's own category, for the perspective the product sees its contributors through. */
    private void grantLinkRead(UUID product, NtrlocPrincipal principal) {
        var category = categoryStore.createCategory("lca-" + UUID.randomUUID(), "test fixture", "ITEM_TYPE", fixture.productTypeId());
        categoryAssignmentService.addItemCategory(product, category.id(), admin, "test reason");
        roles.viewer(fixture.productTypeId()).categories(category.id()).link(fixture.productPerspectiveId(), false, false).grantToUser(principal.id());
    }
}

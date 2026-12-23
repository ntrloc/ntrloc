/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package org.ntrloc.graph.inventory.item.projection;

import org.ntrloc.graph.inventory.item.projection.lang.CollectionProjectionSpec;
import org.ntrloc.graph.inventory.item.projection.lang.ItemProjectionSpec;
import org.ntrloc.graph.inventory.item.projection.lang.LinkProjectionSpec;
import org.ntrloc.graph.inventory.item.projection.lang.ProjectedItem;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.ntrloc.graph.AbstractIntegrationTest;
import org.ntrloc.graph.inventory.item.mutation.CoordinatorTestDomainInitializer;
import org.ntrloc.graph.inventory.item.mutation.LedgerRegisterCoordinator;
import org.ntrloc.graph.inventory.item.ledger.ItemCreateEntry;
import org.ntrloc.graph.inventory.item.ledger.ItemUpdateEntry;
import org.ntrloc.graph.inventory.item.ledger.ItemLinkCreateEntry;
import org.ntrloc.graph.inventory.item.ledger.ItemLinkEndpoint;
import org.ntrloc.graph.security.identity.principal.NtrlocPrincipal;
import org.ntrloc.graph.security.identity.principal.TestPrincipals;
import org.ntrloc.graph.security.identity.user.UserStore;
import org.ntrloc.graph.inventory.lang.Operator;
import org.ntrloc.graph.inventory.lang.PropertyValuePredicate;
import org.springframework.beans.factory.annotation.Autowired;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

// Proves UserInfo actually shows up where the user asked for it: createdBy/updatedBy within a
// real projection response (both single-item and collection), resolved by ProjectedUserInfoEnricher
// at the ItemReadService layer -- going through ItemReadService (not RegisterStore
// directly, unlike RegisterProvenanceIntegrationTest) is the whole point here, since enrichment
// only runs at that layer precisely because RegisterStore must never import the
// security partition.
class ProjectedUserInfoIntegrationTest extends AbstractIntegrationTest {

    @Autowired
    private ItemReadService itemReadService;

    @Autowired
    private LedgerRegisterCoordinator coordinator;

    @Autowired
    private CoordinatorTestDomainInitializer fixture;

    @Autowired
    private UserStore userStore;

    private NtrlocPrincipal ADMIN;

    @BeforeEach
    void setUpAdmin() {
        var user = userStore.createUser("Root", "puiit-root-" + UUID.randomUUID() + "@example.com", true);
        ADMIN = TestPrincipals.of(user.id(), user.displayName(), user.email(), Set.of(), true);
    }

    @Test
    void itemProjection_resolvesCreatedByToRealUserInfo_andLeavesUpdatedByNullUntilActuallyUpdated() {
        var creator = userStore.createUser("Creator Person", "creator-" + UUID.randomUUID() + "@example.com", false);
        var editor = userStore.createUser("Editor Person", "editor-" + UUID.randomUUID() + "@example.com", false);

        UUID itemId = UUID.randomUUID();
        UUID txn = UUID.randomUUID();
        coordinator.prepare(List.of(new ItemCreateEntry(itemId, fixture.productTypeId(),
                Map.of(fixture.namePropertyId(), "Widget"), Map.of(), Set.of())), txn, creator.id(), OffsetDateTime.now());
        coordinator.commit(txn, UUID.randomUUID());

        ProjectedItem afterCreate = itemReadService.project(new ItemProjectionSpec("CoordinatorTestProduct", itemId), "http://binary", ADMIN)
                .orElseThrow();

        assertThat(afterCreate.createdBy().email()).isEqualTo(creator.email());
        // Only ever created, never updated -- updatedBy must be absent, not a UserInfo for the
        // creator (see ProjectedItem's own comment on why create doesn't also count as "updated").
        assertThat(afterCreate.updatedBy()).isNull();

        UUID updateTxn = UUID.randomUUID();
        coordinator.prepare(List.of(new ItemUpdateEntry(itemId, Map.of(fixture.namePropertyId(), "Widget Pro"),
                Map.of(), Set.of(), Set.of(), Set.of())), updateTxn, editor.id(), OffsetDateTime.now());
        coordinator.commit(updateTxn, UUID.randomUUID());

        ProjectedItem afterUpdate = itemReadService.project(new ItemProjectionSpec("CoordinatorTestProduct", itemId), "http://binary", ADMIN)
                .orElseThrow();

        assertThat(afterUpdate.updatedBy().email()).isEqualTo(editor.email());
    }

    @Test
    void collectionProjection_resolvesCreatedByForEveryItem() {
        var creator = userStore.createUser("Collection Creator", "collection-" + UUID.randomUUID() + "@example.com", false);

        UUID itemId = UUID.randomUUID();
        String name = "Gadget-" + itemId;
        UUID txn = UUID.randomUUID();
        coordinator.prepare(List.of(new ItemCreateEntry(itemId, fixture.productTypeId(),
                Map.of(fixture.namePropertyId(), name), Map.of(), Set.of())), txn, creator.id(), OffsetDateTime.now());
        coordinator.commit(txn, UUID.randomUUID());

        // Filtered to this item: other test classes share the database and add their own products,
        // so an unfiltered query's default first page may not include it.
        var result = itemReadService.project(new CollectionProjectionSpec("CoordinatorTestProduct", null, null,
                new PropertyValuePredicate("name", Operator.EQUALS, name)), "http://binary", ADMIN);

        var projected = result.items().stream().filter(i -> i.itemId().equals(itemId)).findFirst().orElseThrow();
        assertThat(projected.createdBy().email()).isEqualTo(creator.email());
    }

    // The link's own createdBy/updatedBy are distinct from the linked item's -- different actors,
    // different moments -- so both have to resolve independently and correctly, not just "some
    // UserInfo shows up somewhere in the tree."
    @Test
    void linkProjection_resolvesCreatedByForBothTheLinkItselfAndTheLinkedItem() {
        var productCreator = userStore.createUser("Product Creator", "product-" + UUID.randomUUID() + "@example.com", false);
        var contributorCreator = userStore.createUser("Contributor Creator", "contributor-" + UUID.randomUUID() + "@example.com", false);
        var linkCreator = userStore.createUser("Link Creator", "link-" + UUID.randomUUID() + "@example.com", false);

        UUID productId = UUID.randomUUID();
        UUID contributorId = UUID.randomUUID();
        UUID setupTxn = UUID.randomUUID();
        coordinator.prepare(List.of(
                new ItemCreateEntry(productId, fixture.productTypeId(), Map.of(fixture.namePropertyId(), "Book"), Map.of(), Set.of())
        ), setupTxn, productCreator.id(), OffsetDateTime.now());
        coordinator.commit(setupTxn, UUID.randomUUID());

        UUID contributorTxn = UUID.randomUUID();
        coordinator.prepare(List.of(
                new ItemCreateEntry(contributorId, fixture.contributorTypeId(), Map.of(fixture.contributorNamePropertyId(), "Author"), Map.of(), Set.of())
        ), contributorTxn, contributorCreator.id(), OffsetDateTime.now());
        coordinator.commit(contributorTxn, UUID.randomUUID());

        UUID linkId = UUID.randomUUID();
        UUID linkTxn = UUID.randomUUID();
        coordinator.prepare(List.of(new ItemLinkCreateEntry(linkId, fixture.linkTypeId(),
                new ItemLinkEndpoint(fixture.productPerspectiveId(), productId),
                new ItemLinkEndpoint(fixture.contributorPerspectiveId(), contributorId),
                Map.of(fixture.rolePropertyId(), "Author"))), linkTxn, linkCreator.id(), OffsetDateTime.now());
        coordinator.commit(linkTxn, UUID.randomUUID());

        ProjectedItem product = itemReadService.project(
                new ItemProjectionSpec("CoordinatorTestProduct", productId, Map.of("products", new LinkProjectionSpec(null))),
                "http://binary", ADMIN).orElseThrow();

        var link = product.links().get("products").get(0);
        assertThat(link.createdBy().email()).isEqualTo(linkCreator.email());
        assertThat(link.item().createdBy().email()).isEqualTo(contributorCreator.email());
    }
}

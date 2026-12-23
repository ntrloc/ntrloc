/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package org.ntrloc.graph.configuration.schema.revision;

import org.ntrloc.graph.configuration.schema.type.SchemaService;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.ntrloc.graph.AbstractIntegrationTest;
import org.ntrloc.graph.runtime.background.BackgroundWorker;
import org.ntrloc.graph.inventory.item.conformance.CardinalityPromotionStore;
import org.ntrloc.graph.inventory.item.conformance.CardinalityPromotions;
import org.ntrloc.graph.inventory.item.conformance.ConformanceRegister;
import org.ntrloc.graph.configuration.schema.mutation.CreateItemDefinitionMutation;
import org.ntrloc.graph.configuration.schema.mutation.CreateLinkDefinitionMutation;
import org.ntrloc.graph.configuration.schema.mutation.CreatePerspectiveDefinitionMutation;
import org.ntrloc.graph.configuration.schema.mutation.UpdatePerspectiveDefinitionMutation;
import org.ntrloc.graph.configuration.schema.view.admin.AdminItemLinkPerspectiveView;
import org.ntrloc.graph.security.identity.user.UserStore;
import org.ntrloc.graph.inventory.item.mutation.lang.ExistingItemReference;
import org.ntrloc.graph.inventory.item.mutation.lang.ItemCreateMutation;
import org.ntrloc.graph.inventory.item.mutation.lang.ItemLinkCreateMutation;
import org.ntrloc.graph.inventory.item.mutation.lang.ItemLinkDeleteMutation;
import org.ntrloc.graph.inventory.item.mutation.lang.ItemLinkMutation;
import org.ntrloc.graph.inventory.item.mutation.lang.MutationRequest;
import org.ntrloc.graph.inventory.item.mutation.MutationRequestProcessor;
import org.ntrloc.graph.inventory.item.mutation.MutationValidationException;
import org.ntrloc.graph.security.identity.principal.NtrlocPrincipal;
import org.ntrloc.graph.security.identity.principal.TestPrincipals;
import org.springframework.beans.factory.annotation.Autowired;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.awaitility.Awaitility.await;

// Items' cardinality revisions (docs/ntrloc-schema-evolution-plan.md step 4.4, decision 23): each item records, per
// perspective, the newest revision of its link-count limits it meets. A link count change is judged by the item's own
// revision, and moves it to the newest it then meets; a lowered maximum is a ratchet (no adding past the latest), and
// a removal can't leave the other end below its minimum. After a new revision, items whose count already meets it move
// up in the background. Products take 0-5 contributors; contributors take any number of products.
class CardinalityConformanceIntegrationTest extends AbstractIntegrationTest {

    private static final Duration PASS = Duration.ofSeconds(30);

    @Autowired
    private SchemaService schemaService;

    @Autowired
    private MutationRequestProcessor processor;

    @Autowired
    private ConformanceRegister conformance;

    @Autowired
    private CardinalityPromotions promotions;

    @Autowired
    private BackgroundWorker worker;

    @Autowired
    private UserStore userStore;

    private String product;
    private String contributor;
    private NtrlocPrincipal admin;

    @BeforeEach
    void productsAndContributors() {
        product = "Product " + UUID.randomUUID();
        contributor = "Contributor " + UUID.randomUUID();
        schemaService.applyMutations(List.of(new CreateItemDefinitionMutation(product, "d", List.of(), null, false, null),
                new CreateItemDefinitionMutation(contributor, "d", List.of(), null, false, null)));
        schemaService.applyMutations(List.of(new CreateLinkDefinitionMutation(List.of(), List.of(
                new CreatePerspectiveDefinitionMutation(typeId(product), "contributors", "d", 0, 5),
                new CreatePerspectiveDefinitionMutation(typeId(contributor), "products", "d", 0, null)), List.of())));
        var user = userStore.createUser("Admin", "cardinality-" + UUID.randomUUID() + "@example.com", true);
        admin = TestPrincipals.of(user.id(), "Admin", user.email(), Set.of(), true);
    }

    @AfterEach
    void workerRunning() {
        worker.start();
        await().atMost(PASS).until(() -> passes().isEmpty());
    }

    @Test
    void aNewItem_isAtEachPerspectivesLatestRevision() {
        setLimits(contributors(), "contributors", 0, 3);

        UUID aProduct = create(product);

        assertThat(conformance.cardinality(aProduct)).containsExactlyEntriesOf(Map.of(contributors().id(), 2));
    }

    @Test
    void anItemOverALoweredMaximum_canDropLinks_butNotAddThem() {
        UUID aProduct = create(product);
        List<UUID> links = linkContributors(aProduct, 4);
        setLimits(contributors(), "contributors", 0, 3);
        awaitPasses();

        assertThatThrownBy(() -> linkContributors(aProduct, 1))
                .isInstanceOf(MutationValidationException.class)
                .satisfies(e -> assertThat(((MutationValidationException) e).errors())
                        .anyMatch(err -> err.message().equals("Perspective 'contributors' allows a maximum of 3 link(s), but found 5")));
        assertThat(revision(aProduct, contributors())).isEqualTo(1);

        unlink(links.getFirst());

        assertThat(revision(aProduct, contributors())).isEqualTo(2);
    }

    @Test
    void removingAnItemsLastLink_belowItsMinimum_isRefused() {
        UUID aContributor = create(contributor);
        UUID link = linkContributors(create(product), aContributor);
        setLimits(products(), "products", 1, null);
        await().atMost(PASS).until(() -> revision(aContributor, products()) == 2);

        assertThatThrownBy(() -> unlink(link))
                .isInstanceOf(MutationValidationException.class)
                .satisfies(e -> assertThat(((MutationValidationException) e).errors())
                        .anyMatch(err -> err.message().equals("Perspective 'products' requires a minimum of 1 link(s), but found 0")));
    }

    // Decision 18, for link counts: the contributor is still at revision 1, where it needs no products.
    @Test
    void beforeItIsPromoted_anItemsOwnRevisionDecides() {
        UUID aContributor = create(contributor);
        UUID link = linkContributors(create(product), aContributor);
        worker.stop();
        setLimits(products(), "products", 1, null);

        unlink(link);

        assertThat(revision(aContributor, products())).isEqualTo(1);
    }

    @Test
    void anItemBelowARaisedMinimum_staysAtItsRevision_untilALinkMeetsIt() {
        UUID aContributor = create(contributor);
        setLimits(products(), "products", 1, null);
        awaitPasses();
        assertThat(revision(aContributor, products())).isEqualTo(1);

        linkContributors(create(product), aContributor);

        assertThat(revision(aContributor, products())).isEqualTo(2);
    }

    @Test
    void afterANewRevision_itemsWhoseCountMeetsIt_arePromoted_andTheRestStay() {
        UUID two = create(product);
        linkContributors(two, 2);
        UUID four = create(product);
        linkContributors(four, 4);

        setLimits(contributors(), "contributors", 0, 3);
        awaitPasses();

        assertThat(revision(two, contributors())).isEqualTo(2);
        assertThat(revision(four, contributors())).isEqualTo(1);
    }

    @Test
    void whileAPassIsUnderWay_operationsListsIt() {
        linkContributors(create(product), 2);
        worker.stop();

        setLimits(contributors(), "contributors", 0, 3);

        assertThat(passes()).singleElement().satisfies(pass -> {
            assertThat(pass.toRevision()).isEqualTo(2);
            assertThat(pass.itemsLeft()).isEqualTo(1);
            assertThat(pass.perspectiveName()).isEqualTo(product + ".contributors");
        });
    }

    // --- Helpers ---

    private UUID create(String typeName) {
        return processor.process(new MutationRequest(List.of(new ItemCreateMutation(null, typeName, Map.of())), List.of()), admin)
                .items().getFirst().itemId();
    }

    // Links `count` new contributors to the product.
    private List<UUID> linkContributors(UUID aProduct, int count) {
        List<ItemLinkMutation> links = new ArrayList<>();
        for (int i = 0; i < count; i++) links.add(linkOf(aProduct, create(contributor)));
        return processor.process(new MutationRequest(List.of(), links), admin).itemLinks().stream().map(l -> l.linkId()).toList();
    }

    private UUID linkContributors(UUID aProduct, UUID aContributor) {
        return processor.process(new MutationRequest(List.of(), List.of(linkOf(aProduct, aContributor))), admin).itemLinks().getFirst().linkId();
    }

    private static ItemLinkCreateMutation linkOf(UUID aProduct, UUID aContributor) {
        return new ItemLinkCreateMutation(new ExistingItemReference(aProduct), "contributors", new ExistingItemReference(aContributor), Map.of());
    }

    private void unlink(UUID link) {
        processor.process(new MutationRequest(List.of(), List.of(new ItemLinkDeleteMutation(link))), admin);
    }

    private void setLimits(AdminItemLinkPerspectiveView perspective, String name, int min, Integer max) {
        schemaService.applyMutations(List.of(new UpdatePerspectiveDefinitionMutation(perspective.id(), name, perspective.description(), min, max)));
    }

    private int revision(UUID item, AdminItemLinkPerspectiveView perspective) {
        return conformance.cardinality(item).getOrDefault(perspective.id(), 0);
    }

    private void awaitPasses() {
        await().atMost(PASS).until(() -> passes().isEmpty());
    }

    private List<CardinalityPromotionStore.Pass> passes() {
        Set<UUID> ours = Set.of(contributors().id(), products().id());
        return promotions.passes().stream().filter(p -> ours.contains(p.perspectiveId())).toList();
    }

    private AdminItemLinkPerspectiveView contributors() {
        return perspective(product, "contributors");
    }

    private AdminItemLinkPerspectiveView products() {
        return perspective(contributor, "products");
    }

    private AdminItemLinkPerspectiveView perspective(String typeName, String name) {
        return schemaService.getAdminSchema().items().stream().filter(t -> t.name().equals(typeName)).findFirst().orElseThrow()
                .links().get(name).getFirst();
    }

    private UUID typeId(String name) {
        return schemaService.getAdminSchema().items().stream().filter(t -> t.name().equals(name)).findFirst().orElseThrow().id();
    }
}

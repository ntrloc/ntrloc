/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package org.ntrloc.graph.configuration.schema.revision;

import org.ntrloc.graph.configuration.schema.state.TransitionKind;
import org.ntrloc.graph.configuration.schema.type.SchemaService;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.ntrloc.graph.AbstractIntegrationTest;
import org.ntrloc.graph.runtime.background.BackgroundWorker;
import org.ntrloc.graph.inventory.item.conformance.CardinalityPromotions;
import org.ntrloc.graph.inventory.item.conformance.ConformanceRegister;
import org.ntrloc.graph.configuration.schema.PropertyCardinality;
import org.ntrloc.graph.configuration.schema.PropertyType;
import org.ntrloc.graph.configuration.schema.PropertyUsage;
import org.ntrloc.graph.configuration.schema.mutation.CreateItemDefinitionMutation;
import org.ntrloc.graph.configuration.schema.mutation.CreateLinkDefinitionMutation;
import org.ntrloc.graph.configuration.schema.mutation.CreatePerspectiveDefinitionMutation;
import org.ntrloc.graph.configuration.schema.mutation.CreatePropertyDefinitionMutation;
import org.ntrloc.graph.configuration.schema.mutation.UpdatePerspectiveDefinitionMutation;
import org.ntrloc.graph.configuration.schema.mutation.UpdatePropertyDefinitionMutation;
import org.ntrloc.graph.configuration.schema.view.admin.AdminItemLinkPerspectiveView;
import org.ntrloc.graph.configuration.schema.revision.CardinalityRevisionStore.Revision;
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
import org.ntrloc.graph.inventory.item.conformance.TransitionProgress;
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

// Going-forward cardinality (docs/ntrloc-schema-evolution-plan.md step 4.5, decision 20): a minimum on create binds new
// items only, and a maximum going forward only stops links being added. Neither makes a revision: existing items meet
// them as they are. Each opens a transition, counting the items still short of the minimum or over the maximum; making
// the limit apply to every item is a tightening, so a new revision. Products take contributors, who take any number of
// products; a contributor's link to a product may carry a role.
class GoingForwardCardinalityIntegrationTest extends AbstractIntegrationTest {

    private static final Duration PASS = Duration.ofSeconds(30);

    @Autowired
    private SchemaService schemaService;

    @Autowired
    private CardinalityRevisions revisions;

    @Autowired
    private MutationRequestProcessor processor;

    @Autowired
    private ConformanceRegister conformance;

    @Autowired
    private CardinalityPromotions promotions;

    @Autowired
    private TransitionProgress transitions;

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
        schemaService.applyMutations(List.of(new CreateLinkDefinitionMutation(List.of(new CreatePropertyDefinitionMutation(
                "role", "d", PropertyType.STRING, PropertyCardinality.SINGLE, PropertyUsage.OPTIONAL, false)), List.of(
                new CreatePerspectiveDefinitionMutation(typeId(product), "contributors", "d", 0, 5),
                new CreatePerspectiveDefinitionMutation(typeId(contributor), "products", "d", 0, null)), List.of())));
        var user = userStore.createUser("Admin", "going-forward-" + UUID.randomUUID() + "@example.com", true);
        admin = TestPrincipals.of(user.id(), "Admin", user.email(), Set.of(), true);
    }

    @AfterEach
    void passesDone() {
        worker.start();
        Set<UUID> ours = Set.of(contributors().id(), products().id());
        await().atMost(PASS).until(() -> promotions.passes().stream().noneMatch(p -> ours.contains(p.perspectiveId())));
    }

    @Test
    void aMinimumOnCreate_bindsNewItems_andMakesNoRevision() {
        UUID existing = create(product);

        setContributors(2, 5, true, false);

        assertThat(revisions.from(contributors().id(), 1)).containsExactly(new Revision(1, 2, 5, true, false));
        assertThat(conformance.cardinality(existing)).containsEntry(contributors().id(), 1);
        assertThatThrownBy(() -> create(product))
                .isInstanceOf(MutationValidationException.class)
                .satisfies(e -> assertThat(((MutationValidationException) e).errors())
                        .anyMatch(err -> err.message().equals("Perspective 'contributors' requires a minimum of 2 link(s), but found 0")));
    }

    // Like required on create, a ratchet: an existing item needn't have the links, but can't lose them once it does.
    @Test
    void underAMinimumOnCreate_anItemCanGainLinks_butNoRemovalLeavesItBelowIt() {
        UUID aProduct = create(product);
        UUID first = link(aProduct, create(contributor));
        setContributors(2, 5, true, false);

        UUID second = link(aProduct, create(contributor));
        link(aProduct, create(contributor));
        unlink(second);

        assertThatThrownBy(() -> unlink(first))
                .isInstanceOf(MutationValidationException.class)
                .satisfies(e -> assertThat(((MutationValidationException) e).errors())
                        .anyMatch(err -> err.message().equals("Perspective 'contributors' requires a minimum of 2 link(s), but found 1")));
    }

    @Test
    void aMaximumGoingForward_keepsAnItemsLinks_butStopsItAddingMore() {
        UUID aProduct = create(product);
        List<UUID> links = linkContributors(aProduct, 4);

        setContributors(0, 3, false, true);

        assertThat(revisions.from(contributors().id(), 1)).containsExactly(new Revision(1, 0, 3, false, true));
        assertThatThrownBy(() -> link(aProduct, create(contributor)))
                .isInstanceOf(MutationValidationException.class)
                .satisfies(e -> assertThat(((MutationValidationException) e).errors())
                        .anyMatch(err -> err.message().equals("Perspective 'contributors' allows a maximum of 3 link(s), but found 5")));
        unlink(links.getFirst());
        assertThat(conformance.cardinality(aProduct)).containsEntry(contributors().id(), 1);
    }

    // Closing the transition: the limit now applies to every item, so existing items are judged by it.
    @Test
    void makingAMaximumApplyToEveryItem_isANewRevision_andItemsWithinItMoveUp() {
        UUID within = create(product);
        linkContributors(within, 2);
        UUID over = create(product);
        linkContributors(over, 4);
        setContributors(0, 3, false, true);

        setContributors(0, 3, false, false);

        assertThat(revisions.from(contributors().id(), 1)).containsExactly(new Revision(1, 0, 3, false, true), new Revision(2, 0, 3));
        await().atMost(PASS).until(() -> conformance.cardinality(within).get(contributors().id()) == 2);
        assertThat(conformance.cardinality(over)).containsEntry(contributors().id(), 1);
    }

    @Test
    void aMinimumOnCreate_opensATransition_countingTheItemsBelowIt_untilNoneAre() {
        UUID none = create(product);
        UUID one = create(product);
        link(one, create(contributor));
        linkContributors(create(product), 2);

        setContributors(2, 5, true, false);

        assertThat(transitions.forType(typeId(product))).singleElement().satisfies(t -> {
            assertThat(t.subject()).isEqualTo("contributors");
            assertThat(t.kind()).isEqualTo(TransitionKind.MINIMUM_ON_CREATE);
            assertThat(t.unit()).isEqualTo(TransitionProgress.Unit.ITEMS);
            assertThat(t.remaining()).isEqualTo(2);
            assertThat(t.of()).isEqualTo(3);
            assertThat(t.readyToClose()).isFalse();
        });

        linkContributors(none, 2);
        link(one, create(contributor));
        assertThat(transitions.forType(typeId(product))).singleElement().satisfies(t -> {
            assertThat(t.remaining()).isZero();
            assertThat(t.readyToClose()).isTrue();
        });
    }

    @Test
    void aMaximumGoingForward_countsTheItemsOverIt_andTheTransitionEndsWithTheSetting() {
        linkContributors(create(product), 4);
        linkContributors(create(product), 3);

        setContributors(0, 3, false, true);
        assertThat(transitions.forType(typeId(product))).singleElement().satisfies(t -> {
            assertThat(t.kind()).isEqualTo(TransitionKind.MAXIMUM_GOING_FORWARD);
            assertThat(t.remaining()).isEqualTo(1);
        });

        setContributors(0, 5, false, false);
        assertThat(transitions.forType(typeId(product))).isEmpty();
    }

    // A link property's transition counts links; each end's type sees it, through its own perspective.
    @Test
    void aLinkPropertyRequiredOnCreate_countsTheLinksLackingIt() {
        UUID aProduct = create(product);
        link(aProduct, create(contributor), Map.of("role", "author"));
        link(aProduct, create(contributor), Map.of());

        UUID role = schemaService.getAdminSchema().links().stream().filter(l -> l.id().equals(contributors().linkId())).findFirst().orElseThrow()
                .properties().getFirst().id();
        schemaService.applyMutations(List.of(new UpdatePropertyDefinitionMutation(role, "role", "d", PropertyCardinality.SINGLE,
                PropertyUsage.REQUIRED_ON_CREATE, false)));

        assertThat(transitions.forType(typeId(product))).singleElement().satisfies(t -> {
            assertThat(t.subject()).isEqualTo("role");
            assertThat(t.unit()).isEqualTo(TransitionProgress.Unit.LINKS);
            assertThat(t.through()).isEqualTo("contributors");
            assertThat(t.remaining()).isEqualTo(1);
            assertThat(t.of()).isEqualTo(2);
        });
        assertThat(transitions.forType(typeId(contributor))).singleElement().satisfies(t -> assertThat(t.through()).isEqualTo("products"));
    }

    // --- Helpers ---

    private void setContributors(int min, Integer max, boolean minimumOnCreate, boolean maximumGoingForward) {
        AdminItemLinkPerspectiveView p = contributors();
        schemaService.applyMutations(List.of(new UpdatePerspectiveDefinitionMutation(p.id(), "contributors", p.description(), min, max,
                minimumOnCreate, maximumGoingForward)));
    }

    private UUID create(String typeName) {
        return processor.process(new MutationRequest(List.of(new ItemCreateMutation(null, typeName, Map.of())), List.of()), admin)
                .items().getFirst().itemId();
    }

    private List<UUID> linkContributors(UUID aProduct, int count) {
        List<ItemLinkMutation> links = new ArrayList<>();
        for (int i = 0; i < count; i++) links.add(linkOf(aProduct, create(contributor), Map.of()));
        return processor.process(new MutationRequest(List.of(), links), admin).itemLinks().stream().map(l -> l.linkId()).toList();
    }

    private UUID link(UUID aProduct, UUID aContributor) {
        return link(aProduct, aContributor, Map.of());
    }

    private UUID link(UUID aProduct, UUID aContributor, Map<String, Object> properties) {
        return processor.process(new MutationRequest(List.of(), List.of(linkOf(aProduct, aContributor, properties))), admin).itemLinks().getFirst().linkId();
    }

    private static ItemLinkCreateMutation linkOf(UUID aProduct, UUID aContributor, Map<String, Object> properties) {
        return new ItemLinkCreateMutation(new ExistingItemReference(aProduct), "contributors", new ExistingItemReference(aContributor), properties);
    }

    private void unlink(UUID link) {
        processor.process(new MutationRequest(List.of(), List.of(new ItemLinkDeleteMutation(link))), admin);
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

/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package org.ntrloc.graph.configuration.access.pipeline;

import org.ntrloc.graph.configuration.access.lang.AddCategories;
import org.ntrloc.graph.configuration.access.lang.End;
import org.ntrloc.graph.configuration.access.lang.Gate;
import org.ntrloc.graph.configuration.access.lang.Pipeline;
import org.ntrloc.graph.configuration.access.lang.PipelineLayout;
import org.ntrloc.graph.configuration.access.lang.Route;
import org.ntrloc.graph.configuration.access.lang.Start;
import org.ntrloc.graph.inventory.item.mutation.LedgerRegisterCoordinator;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.ntrloc.graph.AbstractIntegrationTest;
import org.ntrloc.graph.TestRoles;
import org.ntrloc.graph.configuration.access.lang.Condition;
import org.ntrloc.graph.configuration.access.lang.predicate.IsTruePredicate;
import org.ntrloc.graph.configuration.access.lang.Self;
import org.ntrloc.graph.configuration.access.lang.StepToItem;
import org.ntrloc.graph.configuration.access.lang.StepToProperty;
import org.ntrloc.graph.configuration.access.category.CategoryStore;
import org.ntrloc.graph.inventory.item.ledger.ItemUpdateEntry;
import org.ntrloc.graph.inventory.item.ledger.LedgerEntry;
import org.ntrloc.graph.inventory.item.ledger.LedgerStoreReader;
import org.ntrloc.graph.inventory.item.conformance.ConformanceRegister;
import org.ntrloc.graph.inventory.item.conformance.LinkConformanceRegister;
import org.ntrloc.graph.inventory.item.RegisterStore;
import org.ntrloc.graph.security.identity.user.UserStore;
import org.ntrloc.graph.inventory.item.mutation.lang.ExistingItemReference;
import org.ntrloc.graph.inventory.item.mutation.lang.ItemCreateMutation;
import org.ntrloc.graph.inventory.item.mutation.lang.ItemMutation;
import org.ntrloc.graph.inventory.item.mutation.lang.ItemUpdateMutation;
import org.ntrloc.graph.inventory.item.mutation.lang.ItemLinkCreateMutation;
import org.ntrloc.graph.inventory.item.mutation.lang.ItemLinkDeleteMutation;
import org.ntrloc.graph.inventory.item.mutation.lang.MutationRequest;
import org.ntrloc.graph.inventory.item.mutation.MutationRequestProcessor;
import org.ntrloc.graph.inventory.item.mutation.lang.MutationResponse;
import org.ntrloc.graph.inventory.item.mutation.lang.MutationValidationResponse;
import org.ntrloc.graph.inventory.item.mutation.lang.NewItemReference;
import org.ntrloc.graph.security.identity.principal.NtrlocPrincipal;
import org.ntrloc.graph.security.identity.principal.TestPrincipals;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.test.web.reactive.server.WebTestClient;

import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Covers categorized from their Product (docs/ntrloc-pipeline-links-plan.md): the pipeline decides against the
 * register as the transaction will leave it (step 1), so a Cover made with its link -- and with its Product, in one
 * request -- is categorized when it's made; and a change to its Product, or to which Product it has, categorizes it
 * again in the same transaction (steps 2-3). Validation decides as the write does (step 4).
 */
class CoverCategoryAcrossLinkIntegrationTest extends AbstractIntegrationTest {

    @Autowired
    private WebTestClient webTestClient;

    @Autowired
    private CoverTestDomainInitializer fixture;

    @Autowired
    private CategoryStore categoryStore;

    @Autowired
    private CategoryDecisionPipelineStore pipelineStore;

    @Autowired
    private RegisterStore registerStore;

    @Autowired
    private ConformanceRegister conformanceRegister;

    @Autowired
    private LinkConformanceRegister linkConformanceRegister;

    @Autowired
    private LedgerStoreReader ledger;

    @Autowired
    private LedgerRegisterCoordinator coordinator;

    @Autowired
    private MutationRequestProcessor processor;

    @Autowired
    private TestRoles roles;

    @Autowired
    private UserStore userStore;

    private UUID embargoedCover;

    @BeforeEach
    void setUp() {
        webTestClient = webTestClient.mutate().defaultHeader(HttpHeaders.AUTHORIZATION, bearerTokenFor("root@example.com")).build();
        fixture.removeCoverPipeline();
        embargoedCover = categoryStore.createCategory("Embargoed cover " + UUID.randomUUID(), "d", "ITEM_TYPE", fixture.coverTypeId()).id();
        pipelineStore.createPipeline(fixture.coverTypeId(), embargoedCoverPipeline(), new PipelineLayout(Map.of(), Map.of()));
    }

    // product.embargoed is true -> Add "Embargoed cover".
    private Pipeline embargoedCoverPipeline() {
        Condition productEmbargoed = new Condition(UUID.randomUUID(),
                new StepToItem(fixture.productPerspectiveId(), false, new StepToProperty(fixture.embargoedPropertyId(), false, new Self())),
                new IsTruePredicate(null));
        AddCategories add = new AddCategories(UUID.randomUUID(), Gate.of(productEmbargoed.id()), List.of(embargoedCover));
        Start start = new Start(UUID.randomUUID());
        End end = new End(UUID.randomUUID());
        return new Pipeline(UUID.randomUUID(), List.of(productEmbargoed), List.of(add), start, end,
                List.of(new Route(start.id(), List.of(add.id())), new Route(add.id(), List.of(end.id()))));
    }

    @Test
    void aCoverMadeWithItsProductInOneRequest_isCategorizedFromThatProduct() {
        MutationResponse response = submit(new MutationRequest(
                List.of(product("p", true), cover("c")),
                List.of(new ItemLinkCreateMutation(new NewItemReference("c"), "product", new NewItemReference("p"), Map.of()))));

        assertThat(registerStore.getCategoryIdsForItem(itemId(response, "c"))).containsExactly(embargoedCover);
    }

    @Test
    void aCoverMadeForAnExistingEmbargoedProduct_isCategorized() {
        UUID productId = itemId(submit(new MutationRequest(List.of(product("p", true)), List.of())), "p");

        MutationResponse response = submit(new MutationRequest(List.of(cover("c")),
                List.of(new ItemLinkCreateMutation(new NewItemReference("c"), "product", new ExistingItemReference(productId), Map.of()))));

        assertThat(registerStore.getCategoryIdsForItem(itemId(response, "c"))).containsExactly(embargoedCover);
    }

    @Test
    void aCoverOfAProductNotEmbargoed_isNot() {
        MutationResponse response = submit(new MutationRequest(
                List.of(product("p", false), cover("c")),
                List.of(new ItemLinkCreateMutation(new NewItemReference("c"), "product", new NewItemReference("p"), Map.of()))));

        assertThat(registerStore.getCategoryIdsForItem(itemId(response, "c"))).isEmpty();
    }

    @Test
    void aPreparedTransaction_leavesOnlyItsStaging_andAbortingItLeavesNothing() {
        MutationResponse prepared = submit(new MutationRequest(
                List.of(product("p", true), cover("c")),
                List.of(new ItemLinkCreateMutation(new NewItemReference("c"), "product", new NewItemReference("p"), Map.of())),
                false));
        UUID coverId = itemId(prepared, "c");
        UUID linkId = prepared.itemLinks().getFirst().linkId();

        // The preview was rolled back: nothing is committed, and nothing outside the register was posted.
        assertThat(registerStore.findItemTypeId(coverId)).isEmpty();
        assertThat(registerStore.getCategoryIdsForItem(coverId)).isEmpty();
        assertThat(conformanceRegister.current(coverId)).isEmpty();
        assertThat(linkConformanceRegister.current(linkId)).isEmpty();

        webTestClient.post().uri("/api/mutation/{id}/abort", prepared.transactionId()).exchange().expectStatus().is2xxSuccessful();

        assertThat(registerStore.findItemTypeId(coverId)).isEmpty();
        assertThat(conformanceRegister.current(coverId)).isEmpty();
    }

    @Test
    void embargoingAProduct_categorizesItsCover_inTheSameTransaction() {
        MutationResponse made = coverWithNewProduct(false);
        UUID productId = itemId(made, "p");
        UUID coverId = itemId(made, "c");

        MutationResponse embargo = submit(new MutationRequest(List.of(new ItemUpdateMutation(productId, Map.of("embargoed", true))), List.of()));

        assertThat(registerStore.getCategoryIdsForItem(coverId)).containsExactly(embargoedCover);
        assertThat(ledger.readTransaction(embargo.transactionId())).anySatisfy(entry -> {
            assertThat(entry).isInstanceOf(ItemUpdateEntry.class);
            assertThat(((ItemUpdateEntry) entry).itemId()).isEqualTo(coverId);
        });
    }

    // The Cover is edited in the same request that embargoes its Product: its category goes into its own entry, the one
    // the edit makes, not a second one.
    @Test
    void aCoverEditedWhileItsProductIsEmbargoed_getsTheCategoryInItsOwnEntry() {
        MutationResponse made = coverWithNewProduct(false);
        UUID productId = itemId(made, "p");
        UUID coverId = itemId(made, "c");

        MutationResponse both = submit(new MutationRequest(List.of(
                new ItemUpdateMutation(coverId, Map.of("title", "Renamed")),
                new ItemUpdateMutation(productId, Map.of("embargoed", true))), List.of()));

        assertThat(ledger.readTransaction(both.transactionId()))
                .filteredOn(entry -> entry instanceof ItemUpdateEntry e && e.itemId().equals(coverId))
                .singleElement()
                .isInstanceOfSatisfying(ItemUpdateEntry.class, e -> {
                    assertThat(e.properties()).containsValue("Renamed");
                    assertThat(e.categoriesAdded()).extracting(c -> c.categoryId()).containsExactly(embargoedCover);
                });
        assertThat(registerStore.getCategoryIdsForItem(coverId)).containsExactly(embargoedCover);
    }

    @Test
    void liftingTheEmbargo_takesTheCategoryOffItsCover() {
        MutationResponse made = coverWithNewProduct(true);
        UUID coverId = itemId(made, "c");

        submit(new MutationRequest(List.of(new ItemUpdateMutation(itemId(made, "p"), Map.of("embargoed", false))), List.of()));

        assertThat(registerStore.getCategoryIdsForItem(coverId)).isEmpty();
    }

    @Test
    void movingACoverToAnEmbargoedProduct_categorizesIt_andBackAgain() {
        MutationResponse made = coverWithNewProduct(false);
        UUID coverId = itemId(made, "c");
        UUID embargoedProductId = itemId(submit(new MutationRequest(List.of(product("e", true)), List.of())), "e");

        MutationResponse moved = submit(new MutationRequest(List.of(), List.of(
                new ItemLinkDeleteMutation(made.itemLinks().getFirst().linkId()),
                new ItemLinkCreateMutation(new ExistingItemReference(coverId), "product", new ExistingItemReference(embargoedProductId), Map.of()))));
        assertThat(registerStore.getCategoryIdsForItem(coverId)).containsExactly(embargoedCover);

        submit(new MutationRequest(List.of(), List.of(
                new ItemLinkDeleteMutation(moved.itemLinks().getLast().linkId()),
                new ItemLinkCreateMutation(new ExistingItemReference(coverId), "product", new ExistingItemReference(itemId(made, "p")), Map.of()))));
        assertThat(registerStore.getCategoryIdsForItem(coverId)).isEmpty();
    }

    // --- Validation decides as the write does (step 4) ---

    // Makes Covers and Products, and sees only embargoed Covers.
    private NtrlocPrincipal embargoedCoverViewer() {
        var user = userStore.createUser("Viewer", "cover-" + UUID.randomUUID() + "@example.com", false);
        roles.creator(fixture.coverTypeId()).properties(fixture.propertyId(CoverTestDomainInitializer.COVER, "title"))
                .link(fixture.productPerspectiveId(), false, false).grantToUser(user.id());
        roles.creator(fixture.productTypeId()).properties(fixture.propertyId(CoverTestDomainInitializer.PRODUCT, "title"),
                fixture.embargoedPropertyId()).grantToUser(user.id());
        roles.viewer(fixture.coverTypeId()).categories(embargoedCover).grantToUser(user.id());
        return TestPrincipals.of(user.id(), "Viewer", user.email(), Set.of(), false);
    }

    @Test
    void validatingACoverWithAnEmbargoedProduct_findsItInSight_andTheWriteAgrees() {
        NtrlocPrincipal viewer = embargoedCoverViewer();
        MutationRequest request = new MutationRequest(List.of(product("p", true), cover("c")),
                List.of(new ItemLinkCreateMutation(new NewItemReference("c"), "product", new NewItemReference("p"), Map.of())));

        MutationValidationResponse validation = processor.validate(request, viewer);

        assertThat(validation.ready()).isTrue();
        assertThat(validation.warnings()).noneMatch(w -> w.subject().item().equals("$c"));
        UUID coverId = itemId(processor.process(request, viewer), "c");
        assertThat(registerStore.getCategoryIdsForItem(coverId)).containsExactly(embargoedCover);
    }

    @Test
    void validatingACoverWithAProductNotEmbargoed_warnsItWontBeSeen() {
        MutationRequest request = new MutationRequest(List.of(product("p", false), cover("c")),
                List.of(new ItemLinkCreateMutation(new NewItemReference("c"), "product", new NewItemReference("p"), Map.of())));

        MutationValidationResponse validation = processor.validate(request, embargoedCoverViewer());

        assertThat(validation.warnings()).anyMatch(w -> w.subject().item().equals("$c"));
    }

    @Test
    void previewingAnEmbargo_reachesTheCover_leavesNothingWritten_andTheWriteAgrees() {
        MutationResponse made = coverWithNewProduct(false);
        UUID productId = itemId(made, "p");
        UUID coverId = itemId(made, "c");
        ItemUpdateEntry embargo = new ItemUpdateEntry(productId, Map.of(fixture.embargoedPropertyId(), true), Map.of(), Set.of(), Set.of(), Set.of());

        UUID editor = userStore.createUser("Editor", "cover-" + UUID.randomUUID() + "@example.com", false).id();

        List<LedgerEntry> previewed = coordinator.previewCategories(List.of(embargo), editor, OffsetDateTime.now(ZoneOffset.UTC), true);

        assertThat(previewed).filteredOn(e -> e instanceof ItemUpdateEntry u && u.itemId().equals(coverId)).singleElement()
                .satisfies(e -> assertThat(((ItemUpdateEntry) e).categoriesAdded()).extracting(c -> c.categoryId()).containsExactly(embargoedCover));
        assertThat(registerStore.getCategoryIdsForItem(coverId)).isEmpty();
        assertThat(registerStore.currentPropertiesById(productId, fixture.productTypeId())).doesNotContainEntry(fixture.embargoedPropertyId(), true);

        submit(new MutationRequest(List.of(new ItemUpdateMutation(productId, Map.of("embargoed", true))), List.of()));
        assertThat(registerStore.getCategoryIdsForItem(coverId)).containsExactly(embargoedCover);
    }

    private MutationResponse coverWithNewProduct(boolean embargoed) {
        return submit(new MutationRequest(
                List.of(product("p", embargoed), cover("c")),
                List.of(new ItemLinkCreateMutation(new NewItemReference("c"), "product", new NewItemReference("p"), Map.of()))));
    }

    private static ItemMutation product(String refId, boolean embargoed) {
        return new ItemCreateMutation(refId, CoverTestDomainInitializer.PRODUCT, Map.of("title", "A product", "embargoed", embargoed));
    }

    private static ItemMutation cover(String refId) {
        return new ItemCreateMutation(refId, CoverTestDomainInitializer.COVER, Map.of("title", "A cover"));
    }

    private MutationResponse submit(MutationRequest request) {
        return webTestClient.post().uri("/api/mutation").contentType(MediaType.APPLICATION_JSON).bodyValue(request)
                .exchange().expectStatus().isOk().expectBody(MutationResponse.class).returnResult().getResponseBody();
    }

    private static UUID itemId(MutationResponse response, String refId) {
        return response.items().stream().filter(i -> refId.equals(i.refId())).findFirst().orElseThrow().itemId();
    }
}

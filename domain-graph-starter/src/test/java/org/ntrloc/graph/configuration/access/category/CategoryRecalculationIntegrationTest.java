/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package org.ntrloc.graph.configuration.access.category;

import org.ntrloc.graph.inventory.item.mutation.CoordinatorTestDomainInitializer;
import org.ntrloc.graph.inventory.item.mutation.LedgerRegisterCoordinator;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.ntrloc.graph.AbstractIntegrationTest;
import org.ntrloc.graph.configuration.access.lang.AddCategories;
import org.ntrloc.graph.configuration.access.lang.Condition;
import org.ntrloc.graph.configuration.access.lang.End;
import org.ntrloc.graph.configuration.access.lang.Gate;
import org.ntrloc.graph.configuration.access.lang.Pipeline;
import org.ntrloc.graph.configuration.access.lang.PipelineLayout;
import org.ntrloc.graph.configuration.access.lang.Route;
import org.ntrloc.graph.configuration.access.lang.Self;
import org.ntrloc.graph.configuration.access.lang.Start;
import org.ntrloc.graph.configuration.access.lang.StepToProperty;
import org.ntrloc.graph.configuration.access.lang.predicate.StringEqualsPredicate;
import org.ntrloc.graph.configuration.access.pipeline.CategoryDecisionPipelineStore;
import org.ntrloc.graph.inventory.item.ledger.ItemCreateEntry;
import org.ntrloc.graph.inventory.item.ledger.ItemUpdateEntry;
import org.ntrloc.graph.inventory.item.ledger.LedgerEntryRecord;
import org.ntrloc.graph.inventory.item.ledger.LedgerStoreReader;
import org.ntrloc.graph.inventory.item.ledger.PipelineAppliedCategory;
import org.ntrloc.graph.inventory.item.RegisterStore;
import org.ntrloc.graph.security.identity.user.UserStore;
import org.ntrloc.graph.inventory.item.mutation.MutationRequestProcessor;
import org.ntrloc.graph.security.identity.principal.NtrlocPrincipal;
import org.ntrloc.graph.security.identity.principal.TestPrincipals;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpHeaders;
import org.springframework.test.web.reactive.server.WebTestClient;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

// Recalculating an existing item's categories on request: a pipeline otherwise only decides when an item
// is created or something it watches changes, so an item last changed before its pipeline existed (or
// changed) keeps what it had. Recalculating lets the pipelines decide again from the item as it is, and
// ledgers any change like any other -- categories only, attributed to whoever asked.
class CategoryRecalculationIntegrationTest extends AbstractIntegrationTest {

    @Autowired
    private LedgerRegisterCoordinator coordinator;

    @Autowired
    private MutationRequestProcessor processor;

    @Autowired
    private CategoryDecisionPipelineStore pipelineStore;

    @Autowired
    private CategoryStore categoryStore;

    @Autowired
    private RegisterStore registerStore;

    @Autowired
    private LedgerStoreReader ledger;

    @Autowired
    private CoordinatorTestDomainInitializer fixture;

    @Autowired
    private UserStore userStore;

    @Autowired
    private WebTestClient webTestClient;

    private NtrlocPrincipal admin;
    private UUID red;
    private UUID pipelineId;

    @BeforeEach
    void setUp() {
        fixture.removeAutoCreatedPipelines();
        var user = userStore.createUser("Recalculating Admin", "recalc-" + UUID.randomUUID() + "@example.com", true);
        admin = TestPrincipals.of(user.id(), user.displayName(), user.email(), Set.of(), true);
        red = categoryStore.createCategory("recalc-red-" + UUID.randomUUID(), "d", "ITEM_TYPE", fixture.productTypeId()).id();
    }

    @AfterEach
    void removePipeline() {
        if (pipelineId != null) pipelineStore.deletePipeline(pipelineId);
    }

    @Test
    void anItemMadeBeforeItsPipeline_getsItsCategory_whenRecalculated() {
        UUID item = createProduct("red");
        pipelineId = pipelineStore.createPipeline(fixture.productTypeId(), colorIs("red", red), noLayout()).id();
        assertThat(registerStore.getCategoryIdsForItem(item)).doesNotContain(red);

        var recalculation = processor.recalculateCategories(item, admin);

        assertThat(recalculation).hasValueSatisfying(entry -> {
            assertThat(entry.categoriesAdded()).containsExactly(new PipelineAppliedCategory(red, pipelineOf(pipelineId)));
            assertThat(entry.categoriesRemoved()).isEmpty();
        });
        assertThat(registerStore.getCategoryIdsForItem(item)).contains(red);
        // Ledgered like any other change: categories only, by whoever asked.
        LedgerEntryRecord last = ledger.readItemStreamWithMetadata(item).getLast();
        assertThat(last.createdBy()).isEqualTo(admin.id());
        assertThat(((ItemUpdateEntry) last.entry()).properties()).isEmpty();
    }

    @Test
    void recalculatingWhenThePipelinesAlreadyAgree_changesNothing() {
        pipelineId = pipelineStore.createPipeline(fixture.productTypeId(), colorIs("red", red), noLayout()).id();
        UUID item = createProduct("red");
        int entries = ledger.readItemStream(item).size();

        assertThat(processor.recalculateCategories(item, admin)).isEmpty();
        assertThat(ledger.readItemStream(item)).hasSize(entries);
    }

    @Test
    void aCategoryThePipelineNoLongerDecides_isRemoved_whenRecalculated() {
        pipelineId = pipelineStore.createPipeline(fixture.productTypeId(), colorIs("red", red), noLayout()).id();
        UUID item = createProduct("red");
        assertThat(registerStore.getCategoryIdsForItem(item)).contains(red);
        // Edited (the same pipeline, as the editor saves it): now it wants blue.
        pipelineStore.updatePipeline(pipelineId, colorIs("blue", red, pipelineOf(pipelineId)), noLayout());

        var recalculation = processor.recalculateCategories(item, admin);

        assertThat(recalculation).hasValueSatisfying(entry -> assertThat(entry.categoriesRemoved()).hasSize(1));
        assertThat(registerStore.getCategoryIdsForItem(item)).doesNotContain(red);
    }

    @Test
    void onlyAnAdminMayRecalculate() {
        UUID item = createProduct("red");

        webTestClient.post().uri("/api/admin/items/{id}/categories/recalculate", item)
                .header(HttpHeaders.AUTHORIZATION, bearerTokenFor("alice@example.com"))
                .exchange()
                .expectStatus().isForbidden();
        webTestClient.post().uri("/api/admin/items/{id}/categories/recalculate", item)
                .header(HttpHeaders.AUTHORIZATION, bearerTokenFor("root@example.com"))
                .exchange()
                .expectStatus().isOk()
                .expectBody().jsonPath("$.added").isEmpty().jsonPath("$.removed").isEmpty();
    }

    private UUID createProduct(String color) {
        UUID item = UUID.randomUUID();
        UUID txn = UUID.randomUUID();
        coordinator.prepare(List.of(new ItemCreateEntry(item, fixture.productTypeId(), Map.of(fixture.colorPropertyId(), color),
                Map.of(), Set.of())), txn, admin.id(), OffsetDateTime.now());
        coordinator.commit(txn, UUID.randomUUID());
        return item;
    }

    /** The pipeline graph's own id, which a pipeline-applied category is attributed to. */
    private UUID pipelineOf(UUID storedPipelineId) {
        return pipelineStore.findById(storedPipelineId).orElseThrow().pipeline().id();
    }

    private Pipeline colorIs(String value, UUID categoryId) {
        return colorIs(value, categoryId, UUID.randomUUID());
    }

    private Pipeline colorIs(String value, UUID categoryId, UUID graphId) {
        Condition gate = new Condition(UUID.randomUUID(), new StepToProperty(fixture.colorPropertyId(), false, new Self()),
                new StringEqualsPredicate(null, value));
        AddCategories add = new AddCategories(UUID.randomUUID(), Gate.of(gate.id()), List.of(categoryId));
        Start start = new Start(UUID.randomUUID());
        End end = new End(UUID.randomUUID());
        return new Pipeline(graphId, List.of(gate), List.of(add), start, end, List.of(
                new Route(start.id(), List.of(add.id())), new Route(add.id(), List.of(end.id()))));
    }

    private static PipelineLayout noLayout() {
        return new PipelineLayout(Map.of(), Map.of());
    }
}

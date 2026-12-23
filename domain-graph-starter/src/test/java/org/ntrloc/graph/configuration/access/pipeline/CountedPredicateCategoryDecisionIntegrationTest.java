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
import org.ntrloc.graph.configuration.access.lang.ComparisonOperator;
import org.ntrloc.graph.configuration.access.lang.Condition;
import org.ntrloc.graph.configuration.access.lang.predicate.CountedPredicate;
import org.ntrloc.graph.configuration.access.lang.predicate.IsTruePredicate;
import org.ntrloc.graph.configuration.access.lang.predicate.NumberPredicate;
import org.ntrloc.graph.configuration.access.lang.predicate.Predicate;
import org.ntrloc.graph.configuration.access.lang.Self;
import org.ntrloc.graph.configuration.access.lang.predicate.StateEqualsPredicate;
import org.ntrloc.graph.configuration.access.lang.StepToItem;
import org.ntrloc.graph.configuration.access.lang.StepToProperty;
import org.ntrloc.graph.configuration.access.lang.StepToStateMachine;
import org.ntrloc.graph.configuration.access.category.CategoryStore;
import org.ntrloc.graph.inventory.item.RegisterStore;
import org.ntrloc.graph.inventory.item.ledger.ItemUpdateEntry;
import org.ntrloc.graph.inventory.item.mutation.lang.ExistingItemReference;
import org.ntrloc.graph.inventory.item.mutation.lang.ItemCreateMutation;
import org.ntrloc.graph.inventory.item.mutation.lang.ItemUpdateMutation;
import org.ntrloc.graph.inventory.item.mutation.lang.ItemLinkCreateMutation;
import org.ntrloc.graph.inventory.item.mutation.lang.MutationRequest;
import org.ntrloc.graph.inventory.item.mutation.lang.MutationResponse;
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

// Proves the exact live bug this round of work fixed, end to end through the real coordinator and a
// real register (not a fake FactResolver): a CountedPredicate whose subject steps through two levels
// of to-many links (self -> photos (each) -> portfolios (each) -> state machine) used to throw
// UnsupportedOperationException the moment PipelineCategoryDecisionService ever evaluated it --
// SignalEvaluatorTest already covers the pure evaluation logic with an in-memory FactResolver; this
// covers RegisterStore's own FactResolver implementation (linkedItemIds/currentStateId)
// against real register_item_item_link_perspective/register_item_item_link rows.
class CountedPredicateCategoryDecisionIntegrationTest extends AbstractIntegrationTest {

    @Autowired
    private LedgerRegisterCoordinator coordinator;

    @Autowired
    private CategoryDecisionPipelineStore pipelineStore;

    @Autowired
    private CategoryStore categoryStore;

    @Autowired
    private RegisterStore registerStore;

    @Autowired
    private CountedPredicateTestDomainInitializer fixture;

    @Autowired
    private WebTestClient webTestClient;

    @Autowired
    private UserStore userStore;

    // ledger_entry.created_by/register_item.created_by (Part E) are NOT NULL FKs to
    // security_user.id -- setState's direct coordinator.prepare call needs a real, backed actor.
    private UserStore.UserRecord actor;

    @BeforeEach
    void setUp() {
        // Same "root" as MutationControllerIntegrationTest -- see that class's own comment.
        webTestClient = webTestClient.mutate().defaultHeader(HttpHeaders.AUTHORIZATION, bearerTokenFor("root@example.com")).build();
        fixture.removeAutoCreatedPipeline();
        actor = userStore.createUser("Counted Predicate Test Actor", "cpmd-actor-" + UUID.randomUUID() + "@example.com", true);
    }

    // self -> photos (each) -> portfolios (each) -> state machine, subPredicate STATE_EQUALS with no
    // subject of its own (inherits each (photo,portfolio) pair's own resolved state directly),
    // countPredicate "count > 0" -- the exact shape the live Photographer pipeline was authored with.
    // The AddCategories block is gated on this condition alone; a second, unrelated condition
    // ("active") exists purely so the pipeline is ever fetched at all -- see WatchDerivation's own
    // comment: a change to a link perspective id (what the counted condition's own subject
    // references) is never itself a "changed fact" on the item it's declared against, since a link
    // perspective id can never appear in an ItemUpdateEntry's own properties/stateChanges keys. The
    // real pipeline this reproduces was, identically, only ever re-evaluated because it *also*
    // watched an ordinary property (genres) on the same item.
    private Pipeline publishedPortfolioPipeline(UUID categoryId) {
        Condition trigger = new Condition(UUID.randomUUID(),
                new StepToProperty(fixture.activePropertyId(), false, new Self()), new IsTruePredicate(null));

        Predicate counted = new CountedPredicate(
                new StepToItem(fixture.photosPerspectiveId(), true,
                        new StepToItem(fixture.portfoliosPerspectiveId(), true,
                                new StepToStateMachine(fixture.publicationMachineId()))),
                new StateEqualsPredicate(null, fixture.publishedStateId()),
                new NumberPredicate(null, ComparisonOperator.GREATER_THAN, 0, null));
        Condition countedCondition = new Condition(UUID.randomUUID(), null, counted);

        AddCategories add = new AddCategories(UUID.randomUUID(), Gate.of(countedCondition.id()), List.of(categoryId));
        Start start = new Start(UUID.randomUUID());
        End end = new End(UUID.randomUUID());
        return new Pipeline(UUID.randomUUID(), List.of(trigger, countedCondition), List.of(add), start, end, List.of(
                new Route(start.id(), List.of(add.id())),
                new Route(add.id(), List.of(end.id()))));
    }

    private UUID createItem(String itemTypeName, Map<String, Object> properties) {
        MutationResponse response = webTestClient.post().uri("/api/mutation")
                .contentType(MediaType.APPLICATION_JSON)
                .bodyValue(new MutationRequest(List.of(new ItemCreateMutation(null, itemTypeName, properties)), List.of()))
                .exchange()
                .expectStatus().isOk()
                .expectBody(MutationResponse.class)
                .returnResult().getResponseBody();
        return response.items().get(0).itemId();
    }

    private void link(String perspectiveFromFirst, UUID firstItemId, UUID secondItemId) {
        webTestClient.post().uri("/api/mutation")
                .contentType(MediaType.APPLICATION_JSON)
                .bodyValue(new MutationRequest(List.of(), List.of(new ItemLinkCreateMutation(
                        new ExistingItemReference(firstItemId), perspectiveFromFirst, new ExistingItemReference(secondItemId),
                        Map.of()))))
                .exchange()
                .expectStatus().isOk();
    }

    private void updateActive(UUID photographerId, boolean active) {
        webTestClient.post().uri("/api/mutation")
                .contentType(MediaType.APPLICATION_JSON)
                .bodyValue(new MutationRequest(List.of(new ItemUpdateMutation(photographerId, Map.of("active", active))), List.of()))
                .exchange()
                .expectStatus().isOk();
    }

    // Sets a Portfolio's current state directly, bypassing transition execution -- the same
    // low-level mechanism ItemProjectionEngineIntegrationTest's own setState helper
    // uses; this test only needs a recorded current state to read back via the CountedPredicate, not
    // real START/transition wiring.
    private void setState(UUID itemId, UUID stateMachineId, UUID stateId) {
        UUID txn = UUID.randomUUID();
        coordinator.prepare(List.of(new ItemUpdateEntry(itemId, Map.of(), Map.of(stateMachineId, stateId), Set.of(), Set.of(), Set.of())), txn, actor.id(), OffsetDateTime.now());
        coordinator.commit(txn, UUID.randomUUID());
    }

    @Test
    void countedPredicate_overTwoLevelsOfLinkedItems_reflectsTheLinkedPortfoliosCurrentState() {
        UUID categoryId = categoryStore.createCategory("cp-published-" + UUID.randomUUID(), "d", "ITEM_TYPE", fixture.photographerTypeId()).id();
        UUID pipelineId = pipelineStore.createPipeline(fixture.photographerTypeId(),
                publishedPortfolioPipeline(categoryId), new PipelineLayout(Map.of(), Map.of())).id();

        try {
            UUID photographerId = createItem("CountedPredicateTestPhotographer", Map.of());
            UUID photoId = createItem("CountedPredicateTestPhoto", Map.of());
            link("photos", photographerId, photoId);
            UUID portfolioId = createItem("CountedPredicateTestPortfolio", Map.of());
            link("portfolios", photoId, portfolioId);
            setState(portfolioId, fixture.publicationMachineId(), fixture.draftStateId());

            // First real trigger on the Photographer itself -- before this round of work, this
            // single mutation would have thrown UnsupportedOperationException and failed outright
            // the moment the counted condition was evaluated, regardless of the portfolio's state.
            updateActive(photographerId, true);
            assertThat(registerStore.getCategoryIdsForItem(photographerId)).doesNotContain(categoryId);

            // Publishing the portfolio, two links away, re-decides the Photographer in the same
            // transaction (docs/ntrloc-pipeline-links-plan.md step 3): back from the portfolio through
            // its photo to the Photographer, whose pipeline reads its portfolios' state.
            setState(portfolioId, fixture.publicationMachineId(), fixture.publishedStateId());
            assertThat(registerStore.getCategoryIdsForItem(photographerId)).contains(categoryId);

            // And back to draft takes it off again.
            setState(portfolioId, fixture.publicationMachineId(), fixture.draftStateId());
            assertThat(registerStore.getCategoryIdsForItem(photographerId)).doesNotContain(categoryId);
        } finally {
            pipelineStore.deletePipeline(pipelineId);
        }
    }
}

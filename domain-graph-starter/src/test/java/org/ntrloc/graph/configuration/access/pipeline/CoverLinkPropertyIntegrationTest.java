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
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.ntrloc.graph.AbstractIntegrationTest;
import org.ntrloc.graph.configuration.access.lang.Condition;
import org.ntrloc.graph.configuration.access.lang.predicate.IsTruePredicate;
import org.ntrloc.graph.configuration.access.lang.Self;
import org.ntrloc.graph.configuration.access.lang.StepToLink;
import org.ntrloc.graph.configuration.access.lang.StepToProperty;
import org.ntrloc.graph.configuration.access.category.CategoryStore;
import org.ntrloc.graph.inventory.item.ledger.ItemUpdateEntry;
import org.ntrloc.graph.inventory.item.ledger.LedgerStoreReader;
import org.ntrloc.graph.inventory.item.RegisterStore;
import org.ntrloc.graph.inventory.item.mutation.lang.ItemCreateMutation;
import org.ntrloc.graph.inventory.item.mutation.lang.ItemLinkCreateMutation;
import org.ntrloc.graph.inventory.item.mutation.lang.ItemLinkUpdateMutation;
import org.ntrloc.graph.inventory.item.mutation.lang.MutationRequest;
import org.ntrloc.graph.inventory.item.mutation.lang.MutationResponse;
import org.ntrloc.graph.inventory.item.mutation.lang.NewItemReference;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.test.web.reactive.server.WebTestClient;

import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

/** A Cover categorized by a property of its link to its Product, not of either item: the link's `approved`. */
class CoverLinkPropertyIntegrationTest extends AbstractIntegrationTest {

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
    private LedgerStoreReader ledger;

    private UUID approvedCover;

    @BeforeEach
    void setUp() {
        webTestClient = webTestClient.mutate().defaultHeader(HttpHeaders.AUTHORIZATION, bearerTokenFor("root@example.com")).build();
        fixture.removeCoverPipeline();
        approvedCover = categoryStore.createCategory("Approved cover " + UUID.randomUUID(), "d", "ITEM_TYPE", fixture.coverTypeId()).id();
        pipelineStore.createPipeline(fixture.coverTypeId(), approvedLinkPipeline(), new PipelineLayout(Map.of(), Map.of()));
    }

    /** The product link's approved is true -> Add "Approved cover". */
    private Pipeline approvedLinkPipeline() {
        Condition linkApproved = new Condition(UUID.randomUUID(),
                new StepToLink(fixture.productPerspectiveId(), false, new StepToProperty(fixture.approvedLinkPropertyId(), false, new Self())),
                new IsTruePredicate(null));
        AddCategories add = new AddCategories(UUID.randomUUID(), Gate.of(linkApproved.id()), List.of(approvedCover));
        Start start = new Start(UUID.randomUUID());
        End end = new End(UUID.randomUUID());
        return new Pipeline(UUID.randomUUID(), List.of(linkApproved), List.of(add), start, end,
                List.of(new Route(start.id(), List.of(add.id())), new Route(add.id(), List.of(end.id()))));
    }

    @Test
    void aCoverMadeWithAnApprovedLink_isCategorized() {
        UUID coverId = itemId(coverAndProduct(Map.of("approved", true)), "c");

        assertThat(registerStore.getCategoryIdsForItem(coverId)).containsExactly(approvedCover);
    }

    @Test
    void aLinkWithNoApprovedValue_isNotApproved() {
        UUID coverId = itemId(coverAndProduct(Map.of()), "c");

        assertThat(registerStore.getCategoryIdsForItem(coverId)).isEmpty();
    }

    @Test
    void approvingTheLink_categorizesTheCover_inTheSameTransaction_andWithdrawingItTakesItOff() {
        MutationResponse made = coverAndProduct(Map.of("approved", false));
        UUID coverId = itemId(made, "c");
        UUID linkId = made.itemLinks().getFirst().linkId();

        MutationResponse approve = submit(new MutationRequest(List.of(), List.of(new ItemLinkUpdateMutation(linkId, Map.of("approved", true)))));
        assertThat(registerStore.getCategoryIdsForItem(coverId)).containsExactly(approvedCover);
        assertThat(ledger.readTransaction(approve.transactionId()))
                .anySatisfy(entry -> assertThat(entry).isInstanceOfSatisfying(ItemUpdateEntry.class, e -> assertThat(e.itemId()).isEqualTo(coverId)));

        submit(new MutationRequest(List.of(), List.of(new ItemLinkUpdateMutation(linkId, Map.of("approved", false)))));
        assertThat(registerStore.getCategoryIdsForItem(coverId)).isEmpty();
    }

    private MutationResponse coverAndProduct(Map<String, Object> linkProperties) {
        return submit(new MutationRequest(
                List.of(new ItemCreateMutation("p", CoverTestDomainInitializer.PRODUCT, Map.of("title", "A product")),
                        new ItemCreateMutation("c", CoverTestDomainInitializer.COVER, Map.of("title", "A cover"))),
                List.of(new ItemLinkCreateMutation(new NewItemReference("c"), "product", new NewItemReference("p"), linkProperties))));
    }

    private MutationResponse submit(MutationRequest request) {
        return webTestClient.post().uri("/api/mutation").contentType(MediaType.APPLICATION_JSON).bodyValue(request)
                .exchange().expectStatus().isOk().expectBody(MutationResponse.class).returnResult().getResponseBody();
    }

    private static UUID itemId(MutationResponse response, String refId) {
        return response.items().stream().filter(i -> refId.equals(i.refId())).findFirst().orElseThrow().itemId();
    }
}

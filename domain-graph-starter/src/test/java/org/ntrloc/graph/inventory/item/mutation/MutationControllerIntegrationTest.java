/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package org.ntrloc.graph.inventory.item.mutation;

import org.ntrloc.graph.inventory.item.mutation.lang.ExistingItemReference;
import org.ntrloc.graph.inventory.item.mutation.lang.ItemCreateMutation;
import org.ntrloc.graph.inventory.item.mutation.lang.ItemDeleteMutation;
import org.ntrloc.graph.inventory.item.mutation.lang.ItemLinkCreateMutation;
import org.ntrloc.graph.inventory.item.mutation.lang.ItemUpdateMutation;
import org.ntrloc.graph.inventory.item.mutation.lang.MutationErrorResponse;
import org.ntrloc.graph.inventory.item.mutation.lang.MutationRequest;
import org.ntrloc.graph.inventory.item.mutation.lang.MutationResponse;
import org.ntrloc.graph.inventory.item.mutation.lang.NewItemReference;
import org.ntrloc.graph.inventory.item.projection.ItemProjectionEngine;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.ntrloc.graph.AbstractIntegrationTest;
import org.ntrloc.graph.inventory.item.ledger.LedgerStoreReader;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.web.reactive.server.WebTestClient;

import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

class MutationControllerIntegrationTest extends AbstractIntegrationTest {

    private static final String PRODUCT_TYPE = "CoordinatorTestProduct";
    private static final String CONTRIBUTOR_TYPE = "CoordinatorTestContributor";
    private static final String PRODUCT_PERSPECTIVE = "products";
    private static final String CONTRIBUTOR_PERSPECTIVE = "contributors";

    @Autowired
    private WebTestClient webTestClient;

    @Autowired

    private ItemProjectionEngine projectionEngine;

    @Autowired
    private CoordinatorTestDomainInitializer fixture;

    @Autowired
    private LedgerStoreReader ledgerStore;

    @Autowired
    private JdbcClient jdbcClient;

    // MutationController resolves a principal for ledger attribution (ItemWriteService.mutate's own
    // note). "root" is AuthorizationTestDataInitializer's globally-seeded admin
    // (ProcessEngineIntegrationTest already relies on the same one), not a value invented for
    // this file specifically.
    @BeforeEach
    void authenticateAsRoot() {
        webTestClient = webTestClient.mutate().defaultHeader(HttpHeaders.AUTHORIZATION, bearerTokenFor("root@example.com")).build();
    }

    @Test
    void createTwoItemsAndLinkThemInOneRequest_usingRefIdNewReferences() {
        MutationRequest request = new MutationRequest(
                List.of(
                        new ItemCreateMutation("product-1", PRODUCT_TYPE, Map.of("name", "Widget")),
                        new ItemCreateMutation("contributor-1", CONTRIBUTOR_TYPE, Map.of("name", "Ada"))
                ),
                List.of(
                        new ItemLinkCreateMutation(
                                new NewItemReference("product-1"), PRODUCT_PERSPECTIVE, new NewItemReference("contributor-1"),
                                Map.of("role", "author"))
                ));

        MutationResponse response = webTestClient.post().uri("/api/mutation")
                .contentType(MediaType.APPLICATION_JSON)
                .bodyValue(request)
                .exchange()
                .expectStatus().isOk()
                .expectBody(MutationResponse.class)
                .returnResult()
                .getResponseBody();

        assertThat(response.items()).hasSize(2);
        assertThat(response.itemLinks()).hasSize(1);

        UUID productId = response.items().stream().filter(r -> "product-1".equals(r.refId())).findFirst().orElseThrow().itemId();
        UUID contributorId = response.items().stream().filter(r -> "contributor-1".equals(r.refId())).findFirst().orElseThrow().itemId();

        var product = projectionEngine.projectOne(fixture.productTypeId(), productId).orElseThrow();
        assertThat(product.links().values().stream().flatMap(List::stream))
                .anyMatch(link -> link.item().itemId().equals(contributorId) && link.properties().get("role").equals("author"));
    }

    @Test
    void rawJsonWithTypeDiscriminators_deserializesCorrectlyOverHttp() {
        String rawJson = """
                {
                  "items": [
                    { "type": "CREATE", "refId": null, "itemTypeName": "%s", "properties": { "name": "Raw Widget" } }
                  ],
                  "itemLinks": []
                }
                """.formatted(PRODUCT_TYPE);

        webTestClient.post().uri("/api/mutation")
                .contentType(MediaType.APPLICATION_JSON)
                .bodyValue(rawJson)
                .exchange()
                .expectStatus().isOk()
                .expectBody()
                .jsonPath("$.items[0].operation").isEqualTo("CREATE")
                .jsonPath("$.items[0].itemId").exists();
    }

    @Test
    void updateThenDeleteThroughEndpoint_appliesAndCascades() {
        MutationResponse createResponse = webTestClient.post().uri("/api/mutation")
                .contentType(MediaType.APPLICATION_JSON)
                .bodyValue(new MutationRequest(
                        List.of(new ItemCreateMutation("p", PRODUCT_TYPE, Map.of("name", "Widget")),
                                new ItemCreateMutation("c", CONTRIBUTOR_TYPE, Map.of("name", "Ada"))),
                        List.of()))
                .exchange()
                .expectStatus().isOk()
                .expectBody(MutationResponse.class)
                .returnResult().getResponseBody();

        UUID realProductId = createResponse.items().stream().filter(r -> "p".equals(r.refId())).findFirst().orElseThrow().itemId();
        UUID realContributorId = createResponse.items().stream().filter(r -> "c".equals(r.refId())).findFirst().orElseThrow().itemId();

        webTestClient.post().uri("/api/mutation")
                .contentType(MediaType.APPLICATION_JSON)
                .bodyValue(new MutationRequest(List.of(), List.of(
                        new ItemLinkCreateMutation(
                                new ExistingItemReference(realProductId), PRODUCT_PERSPECTIVE, new ExistingItemReference(realContributorId),
                                Map.of())
                )))
                .exchange()
                .expectStatus().isOk();

        webTestClient.post().uri("/api/mutation")
                .contentType(MediaType.APPLICATION_JSON)
                .bodyValue(new MutationRequest(List.of(new ItemUpdateMutation(realProductId, Map.of("name", "Widget Pro"))), List.of()))
                .exchange()
                .expectStatus().isOk();

        var updated = projectionEngine.projectOne(fixture.productTypeId(), realProductId).orElseThrow();
        assertThat(updated.properties()).containsEntry("name", "Widget Pro");

        // Deleting the product alone should auto-cascade the link, per ItemDeleteCascadeExpander.
        webTestClient.post().uri("/api/mutation")
                .contentType(MediaType.APPLICATION_JSON)
                .bodyValue(new MutationRequest(List.of(new ItemDeleteMutation(realProductId)), List.of()))
                .exchange()
                .expectStatus().isOk();

        assertThat(projectionEngine.projectOne(fixture.productTypeId(), realProductId)).isEmpty();
        var survivingContributor = projectionEngine.projectOne(fixture.contributorTypeId(), realContributorId).orElseThrow();
        assertThat(survivingContributor.links().values().stream().flatMap(List::stream)).isEmpty();
    }

    @Test
    void unknownRefId_returnsBadRequestWithBothErrorsInOneResponse() {
        UUID unknownExistingItemId = UUID.randomUUID();
        MutationRequest request = new MutationRequest(List.of(), List.of(
                new ItemLinkCreateMutation(
                        new NewItemReference("does-not-exist"), PRODUCT_PERSPECTIVE, new ExistingItemReference(unknownExistingItemId),
                        Map.of())
        ));

        // Both endpoints are independently invalid (unknown refId, unknown existing item) --
        // both errors must come back together in one response, not just the first one found.
        MutationErrorResponse errorResponse = webTestClient.post().uri("/api/mutation")
                .contentType(MediaType.APPLICATION_JSON)
                .bodyValue(request)
                .exchange()
                .expectStatus().isBadRequest()
                .expectBody(MutationErrorResponse.class)
                .returnResult().getResponseBody();

        assertThat(errorResponse.errors()).hasSize(2);
        assertThat(errorResponse.errors()).anyMatch(e -> e.path().equals("itemLinks[0].item.refId"));
        assertThat(errorResponse.errors()).anyMatch(e -> e.path().equals("itemLinks[0].target.itemId"));
    }

    @Test
    void unknownItemTypeName_returnsBadRequest() {
        MutationRequest request = new MutationRequest(
                List.of(new ItemCreateMutation(null, "NoSuchItemType", Map.of())), List.of());

        MutationErrorResponse errorResponse = webTestClient.post().uri("/api/mutation")
                .contentType(MediaType.APPLICATION_JSON)
                .bodyValue(request)
                .exchange()
                .expectStatus().isBadRequest()
                .expectBody(MutationErrorResponse.class)
                .returnResult().getResponseBody();

        assertThat(errorResponse.errors()).hasSize(1);
        assertThat(errorResponse.errors().get(0).path()).isEqualTo("items[0].itemTypeName");
    }

    @Test
    void multipleUnrelatedValidationErrors_areAllReportedTogether() {
        MutationRequest request = new MutationRequest(
                List.of(
                        new ItemCreateMutation(null, "NoSuchItemType", Map.of()),
                        new ItemCreateMutation(null, PRODUCT_TYPE, Map.of("noSuchProperty", "x")),
                        new ItemUpdateMutation(UUID.randomUUID(), Map.of())
                ),
                List.of());

        MutationErrorResponse errorResponse = webTestClient.post().uri("/api/mutation")
                .contentType(MediaType.APPLICATION_JSON)
                .bodyValue(request)
                .exchange()
                .expectStatus().isBadRequest()
                .expectBody(MutationErrorResponse.class)
                .returnResult().getResponseBody();

        assertThat(errorResponse.errors()).hasSize(3);
        assertThat(errorResponse.errors()).anyMatch(e -> e.path().equals("items[0].itemTypeName"));
        assertThat(errorResponse.errors()).anyMatch(e -> e.path().equals("items[1].properties.noSuchProperty"));
        assertThat(errorResponse.errors()).anyMatch(e -> e.path().equals("items[2].itemId"));
    }

    @Test
    void wrongScalarType_isRejected() {
        MutationRequest request = new MutationRequest(
                List.of(new ItemCreateMutation(null, PRODUCT_TYPE, Map.of("name", 42))), List.of());

        MutationErrorResponse errorResponse = webTestClient.post().uri("/api/mutation")
                .contentType(MediaType.APPLICATION_JSON)
                .bodyValue(request)
                .exchange()
                .expectStatus().isBadRequest()
                .expectBody(MutationErrorResponse.class)
                .returnResult().getResponseBody();

        assertThat(errorResponse.errors()).hasSize(1);
        assertThat(errorResponse.errors().get(0).path()).isEqualTo("items[0].properties.name");
    }

    @Test
    void validValuesAcrossTypesAndCardinalities_areAccepted() {
        MutationRequest request = new MutationRequest(
                List.of(new ItemCreateMutation("p", PRODUCT_TYPE, Map.of(
                        "name", "Widget",
                        "tags", List.of("blue", "small"),
                        "releaseDate", "2026-01-15"
                ))),
                List.of());

        webTestClient.post().uri("/api/mutation")
                .contentType(MediaType.APPLICATION_JSON)
                .bodyValue(request)
                .exchange()
                .expectStatus().isOk();
    }

    @Test
    void nonListValueForSetCardinalityProperty_isRejected() {
        MutationRequest request = new MutationRequest(
                List.of(new ItemCreateMutation(null, PRODUCT_TYPE, Map.of("tags", "not-a-list"))), List.of());

        MutationErrorResponse errorResponse = webTestClient.post().uri("/api/mutation")
                .contentType(MediaType.APPLICATION_JSON)
                .bodyValue(request)
                .exchange()
                .expectStatus().isBadRequest()
                .expectBody(MutationErrorResponse.class)
                .returnResult().getResponseBody();

        assertThat(errorResponse.errors()).hasSize(1);
        assertThat(errorResponse.errors().get(0).path()).isEqualTo("items[0].properties.tags");
    }

    @Test
    void duplicateValuesInSetProperty_areRejected() {
        MutationRequest request = new MutationRequest(
                List.of(new ItemCreateMutation(null, PRODUCT_TYPE, Map.of("tags", List.of("blue", "blue")))), List.of());

        MutationErrorResponse errorResponse = webTestClient.post().uri("/api/mutation")
                .contentType(MediaType.APPLICATION_JSON)
                .bodyValue(request)
                .exchange()
                .expectStatus().isBadRequest()
                .expectBody(MutationErrorResponse.class)
                .returnResult().getResponseBody();

        assertThat(errorResponse.errors()).hasSize(1);
        assertThat(errorResponse.errors().get(0).path()).isEqualTo("items[0].properties.tags");
    }

    @Test
    void invalidDateString_isRejected() {
        MutationRequest request = new MutationRequest(
                List.of(new ItemCreateMutation(null, PRODUCT_TYPE, Map.of("releaseDate", "not-a-date"))), List.of());

        MutationErrorResponse errorResponse = webTestClient.post().uri("/api/mutation")
                .contentType(MediaType.APPLICATION_JSON)
                .bodyValue(request)
                .exchange()
                .expectStatus().isBadRequest()
                .expectBody(MutationErrorResponse.class)
                .returnResult().getResponseBody();

        assertThat(errorResponse.errors()).hasSize(1);
        assertThat(errorResponse.errors().get(0).path()).isEqualTo("items[0].properties.releaseDate");
    }

    // The three commit=false lifecycle scenarios: a mutation itself is implicitly just prepare()
    // (see MutationRequestProcessor.process) -- commit=false stops there, leaving a durably prepared
    // transaction (own database transaction, see LedgerRegisterCoordinatorImpl's REQUIRES_NEW) that
    // must later be explicitly resolved via the commit or abort endpoint.

    @Test
    void mutationWithCommitFalse_leavesLedgerEntriesAndUncommittedRegisterRowsForThatTransaction() {
        MutationRequest request = new MutationRequest(
                List.of(new ItemCreateMutation(null, PRODUCT_TYPE, Map.of("name", "Prepared Widget"))), List.of(), false);

        MutationResponse response = postMutation(request);
        UUID itemId = response.items().get(0).itemId();

        assertThat(ledgerStore.readTransaction(response.transactionId())).isNotEmpty();
        assertThat(uncommittedRegisterItemCount(itemId, response.transactionId())).isEqualTo(1L);
        assertThat(committedRegisterItemCount(itemId)).isEqualTo(0L);
    }

    @Test
    void abortingAPreparedTransaction_removesBothLedgerAndRegisterEntries() {
        MutationRequest request = new MutationRequest(
                List.of(new ItemCreateMutation(null, PRODUCT_TYPE, Map.of("name", "Aborted Widget"))), List.of(), false);
        MutationResponse response = postMutation(request);
        UUID itemId = response.items().get(0).itemId();

        webTestClient.post().uri("/api/mutation/{transactionId}/abort", response.transactionId())
                .exchange()
                .expectStatus().isOk();

        assertThat(ledgerStore.readTransaction(response.transactionId())).isEmpty();
        assertThat(registerItemRowCount(itemId, response.transactionId())).isEqualTo(0L);
    }

    @Test
    void committingAPreparedTransaction_leavesCommittedRegisterRowsAndNoUncommittedOnes() {
        MutationRequest request = new MutationRequest(
                List.of(new ItemCreateMutation(null, PRODUCT_TYPE, Map.of("name", "Committed Widget"))), List.of(), false);
        MutationResponse response = postMutation(request);
        UUID itemId = response.items().get(0).itemId();

        webTestClient.post().uri("/api/mutation/{transactionId}/commit", response.transactionId())
                .exchange()
                .expectStatus().isOk();

        assertThat(ledgerStore.readTransaction(response.transactionId())).isNotEmpty();
        assertThat(committedRegisterItemCount(itemId)).isEqualTo(1L);
        assertThat(uncommittedRegisterItemCount(itemId, response.transactionId())).isEqualTo(0L);
    }

    private MutationResponse postMutation(MutationRequest request) {
        return webTestClient.post().uri("/api/mutation")
                .contentType(MediaType.APPLICATION_JSON)
                .bodyValue(request)
                .exchange()
                .expectStatus().isOk()
                .expectBody(MutationResponse.class)
                .returnResult()
                .getResponseBody();
    }

    private long registerItemRowCount(UUID itemId, UUID transactionId) {
        return jdbcClient.sql("SELECT COUNT(*) FROM register_item WHERE item_id = :itemId AND transaction_id = :transactionId")
                .param("itemId", itemId).param("transactionId", transactionId).query(Long.class).single();
    }

    private long uncommittedRegisterItemCount(UUID itemId, UUID transactionId) {
        return jdbcClient.sql("SELECT COUNT(*) FROM register_item WHERE item_id = :itemId AND transaction_id = :transactionId AND state = 'UNCOMMITTED'")
                .param("itemId", itemId).param("transactionId", transactionId).query(Long.class).single();
    }

    private long committedRegisterItemCount(UUID itemId) {
        return jdbcClient.sql("SELECT COUNT(*) FROM register_item WHERE item_id = :itemId AND state = 'COMMITTED'")
                .param("itemId", itemId).query(Long.class).single();
    }
}

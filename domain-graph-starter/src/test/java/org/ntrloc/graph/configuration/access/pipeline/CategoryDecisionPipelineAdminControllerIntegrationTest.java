/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package org.ntrloc.graph.configuration.access.pipeline;

import org.junit.jupiter.api.Test;
import org.ntrloc.graph.configuration.access.lang.AddCategories;
import org.ntrloc.graph.AbstractIntegrationTest;
import org.ntrloc.graph.inventory.item.mutation.CoordinatorTestDomainInitializer;
import org.ntrloc.graph.configuration.access.pipeline.CategoryDecisionPipelineAdminController.PipelineView;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.test.web.reactive.server.WebTestClient;

import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Pipelines in live are read here -- every item type has one from the moment it exists -- and changed only through a
 * changeset (ChangesetPipelinesIntegrationTest).
 */
class CategoryDecisionPipelineAdminControllerIntegrationTest extends AbstractIntegrationTest {

    private static final String ADMIN = "root@example.com";

    @Autowired
    private WebTestClient webTestClient;

    @Autowired
    private CoordinatorTestDomainInitializer fixture;

    @Test
    void anItemType_hasAPipeline_fromTheStart_readByTypeOrById() {
        PipelineView byType = get("/api/admin/category-decision-pipelines/by-item-type/" + fixture.productTypeId());

        assertThat(byType.itemTypeId()).isEqualTo(fixture.productTypeId());
        assertThat(byType.pipeline().carrierBlocks()).singleElement().isInstanceOf(AddCategories.class);
        assertThat(get("/api/admin/category-decision-pipelines/" + byType.id())).isEqualTo(byType);
    }

    @Test
    void livePipelines_cantBeChangedHere() {
        PipelineView live = get("/api/admin/category-decision-pipelines/by-item-type/" + fixture.productTypeId());

        send(HttpMethod.PUT, "/api/admin/category-decision-pipelines/" + live.id(), Map.of("pipeline", live.pipeline()))
                .expectStatus().isEqualTo(405);
        send(HttpMethod.DELETE, "/api/admin/category-decision-pipelines/" + live.id(), null).expectStatus().isEqualTo(405);
        send(HttpMethod.POST, "/api/admin/category-decision-pipelines", Map.of("itemTypeId", fixture.productTypeId(), "pipeline", live.pipeline()))
                .expectStatus().isEqualTo(405);
    }

    private PipelineView get(String uri) {
        return webTestClient.get().uri(uri).header(HttpHeaders.AUTHORIZATION, bearerTokenFor(ADMIN))
                .exchange().expectStatus().isOk().expectBody(PipelineView.class).returnResult().getResponseBody();
    }

    private WebTestClient.ResponseSpec send(HttpMethod method, String uri, Object body) {
        var request = webTestClient.method(method).uri(uri).header(HttpHeaders.AUTHORIZATION, bearerTokenFor(ADMIN));
        return body == null ? request.exchange() : request.bodyValue(body).exchange();
    }
}

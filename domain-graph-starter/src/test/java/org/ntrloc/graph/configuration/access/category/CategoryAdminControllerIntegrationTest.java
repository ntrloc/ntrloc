/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package org.ntrloc.graph.configuration.access.category;

import org.ntrloc.graph.configuration.access.AccessService;
import org.junit.jupiter.api.Test;
import org.ntrloc.graph.AbstractIntegrationTest;
import org.ntrloc.graph.inventory.item.mutation.CoordinatorTestDomainInitializer;
import org.ntrloc.graph.configuration.access.category.CategoryAdminController.CategoryView;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.test.web.reactive.server.WebTestClient;

import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Categories in live are read here and changed only through a changeset (ChangesetCategoriesIntegrationTest): there's
 * nothing here to change one with.
 */
class CategoryAdminControllerIntegrationTest extends AbstractIntegrationTest {

    private static final String ADMIN = "root@example.com";

    @Autowired
    private WebTestClient webTestClient;

    @Autowired
    private CoordinatorTestDomainInitializer fixture;

    @Autowired
    private AccessService accessService;

    @Autowired
    private org.ntrloc.graph.configuration.access.category.CategoryStoreReader categories;

    @Test
    void liveCategories_areListed() {
        var category = accessService.createCategory("Listed", "Shown here", "ITEM_TYPE", fixture.productTypeId());

        List<CategoryView> listed = webTestClient.get().uri("/api/admin/categories").header(HttpHeaders.AUTHORIZATION, bearerTokenFor(ADMIN))
                .exchange().expectStatus().isOk().expectBodyList(CategoryView.class).returnResult().getResponseBody();

        assertThat(listed).contains(new CategoryView(category.id(), "Listed", "Shown here", "ITEM_TYPE", fixture.productTypeId()));
    }

    @Test
    void liveCategories_cantBeChangedHere() {
        var category = accessService.createCategory("Fixed", null, "ITEM_TYPE", fixture.productTypeId());

        send(HttpMethod.POST, "/api/admin/categories", Map.of("name", "New", "scopeKind", "ITEM_TYPE", "scopeId", fixture.productTypeId()))
                .expectStatus().isEqualTo(405);
        send(HttpMethod.PUT, "/api/admin/categories/" + category.id(), Map.of("name", "Renamed")).expectStatus().isNotFound();
        send(HttpMethod.DELETE, "/api/admin/categories/" + category.id(), null).expectStatus().isNotFound();
        assertThat(categories.getCategoryNames(java.util.Set.of(category.id()))).containsEntry(category.id(), "Fixed");
    }

    private WebTestClient.ResponseSpec send(HttpMethod method, String uri, Object body) {
        var request = webTestClient.method(method).uri(uri).header(HttpHeaders.AUTHORIZATION, bearerTokenFor(ADMIN));
        return body == null ? request.exchange() : request.bodyValue(body).exchange();
    }
}

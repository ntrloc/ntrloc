package org.ntrloc.graph.db.partition.authorization;

import org.junit.jupiter.api.Test;
import org.ntrloc.graph.AbstractIntegrationTest;
import org.ntrloc.graph.db.coordinator.CoordinatorTestDomainInitializer;
import org.ntrloc.graph.db.partition.authorization.CategoryAdminController.CategoryView;
import org.ntrloc.graph.db.partition.authorization.CategoryAdminController.CreateCategoryRequest;
import org.ntrloc.graph.db.partition.authorization.CategoryAdminController.UpdateCategoryRequest;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.test.web.reactive.server.WebTestClient;

import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

// The category admin API, as the Categories editor uses it: create, rename, list, delete -- and the
// requests it turns away.
class CategoryAdminControllerIntegrationTest extends AbstractIntegrationTest {

    @Autowired
    private WebTestClient webTestClient;

    @Autowired
    private CoordinatorTestDomainInitializer fixture;

    @Test
    void aCategory_canBeCreatedRenamedListedAndDeleted() {
        CategoryView created = send(HttpMethod.POST, "/api/admin/categories",
                new CreateCategoryRequest("Restricted", "Few may see it", "ITEM_TYPE", fixture.productTypeId()))
                .expectStatus().isOk().expectBody(CategoryView.class).returnResult().getResponseBody();
        assertThat(created.name()).isEqualTo("Restricted");
        assertThat(created.scopeId()).isEqualTo(fixture.productTypeId());

        CategoryView renamed = send(HttpMethod.PUT, "/api/admin/categories/" + created.id(),
                new UpdateCategoryRequest("Confidential", "Fewer still"))
                .expectStatus().isOk().expectBody(CategoryView.class).returnResult().getResponseBody();
        assertThat(renamed).isEqualTo(new CategoryView(created.id(), "Confidential", "Fewer still", "ITEM_TYPE", fixture.productTypeId()));
        assertThat(listed()).contains(renamed);

        send(HttpMethod.DELETE, "/api/admin/categories/" + created.id(), null).expectStatus().isNoContent();
        assertThat(listed()).extracting(CategoryView::id).doesNotContain(created.id());
    }

    @Test
    void aNewCategory_needsAName_aKnownScopeKind_andAScope() {
        assertRefused(HttpMethod.POST, "/api/admin/categories",
                new CreateCategoryRequest(" ", null, "ITEM_TYPE", fixture.productTypeId()), 400);
        assertRefused(HttpMethod.POST, "/api/admin/categories",
                new CreateCategoryRequest("Restricted", null, "PROPERTY", fixture.productTypeId()), 400);
        assertRefused(HttpMethod.POST, "/api/admin/categories",
                new CreateCategoryRequest("Restricted", null, "ITEM_TYPE", null), 400);
    }

    @Test
    void renaming_needsAName_andACategoryThatStillExists() {
        assertRefused(HttpMethod.PUT, "/api/admin/categories/" + UUID.randomUUID(),
                new UpdateCategoryRequest("", null), 400);
        assertRefused(HttpMethod.PUT, "/api/admin/categories/" + UUID.randomUUID(),
                new UpdateCategoryRequest("Confidential", null), 404);
    }

    private WebTestClient.ResponseSpec send(HttpMethod method, String uri, Object body) {
        var request = webTestClient.method(method).uri(uri).header(HttpHeaders.AUTHORIZATION, bearerTokenFor("root@example.com"));
        return body == null ? request.exchange() : request.bodyValue(body).exchange();
    }

    // Each refused request differs from an accepted one in a single field, so the status says which rule turned it away.
    private void assertRefused(HttpMethod method, String uri, Object body, int status) {
        send(method, uri, body).expectStatus().isEqualTo(status);
    }

    private List<CategoryView> listed() {
        return webTestClient.get().uri("/api/admin/categories").header(HttpHeaders.AUTHORIZATION, bearerTokenFor("root@example.com"))
                .exchange().expectStatus().isOk().expectBodyList(CategoryView.class).returnResult().getResponseBody();
    }
}

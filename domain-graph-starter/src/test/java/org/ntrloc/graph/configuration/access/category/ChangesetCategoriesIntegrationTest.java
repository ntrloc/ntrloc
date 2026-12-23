/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package org.ntrloc.graph.configuration.access.category;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.ntrloc.graph.AbstractIntegrationTest;
import org.ntrloc.graph.TestRoles;
import org.ntrloc.graph.inventory.item.mutation.CoordinatorTestDomainInitializer;
import org.ntrloc.graph.configuration.access.AccessService;
import org.ntrloc.graph.configuration.access.category.CategoryStoreReader.CategoryRecord;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.test.web.reactive.server.WebTestClient;

import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

// Categories in changesets (docs/ntrloc-changesets-plan.md Phase 3): made, renamed and deleted in a changeset, leaving
// live alone until it's applied; each category its own element, saved with the version it was read at; checked against
// the changeset's own roles and pipelines; and reconciled with live when live changes underneath.
class ChangesetCategoriesIntegrationTest extends AbstractIntegrationTest {

    private static final String ADMIN = "root@example.com";

    @Autowired
    private WebTestClient webTestClient;

    @Autowired
    private CoordinatorTestDomainInitializer fixture;

    @Autowired
    private AccessService accessService;

    @Autowired
    private CategoryStoreReader liveCategories;

    @Autowired
    private TestRoles roles;

    private String changesetId;

    @BeforeEach
    @SuppressWarnings("unchecked")
    void anOpenChangeset() {
        discardOpenChangesets();
        changesetId = (String) send(HttpMethod.POST, "/api/changesets", Map.of("name", "Categories test")).expectStatus().isCreated()
                .expectBody(Map.class).returnResult().getResponseBody().get("id");
    }

    @AfterEach
    @SuppressWarnings("unchecked")
    void discardOpenChangesets() {
        List<Map<String, Object>> open = (List<Map<String, Object>>) (List<?>) send(HttpMethod.GET, "/api/changesets", null).expectStatus().isOk()
                .expectBodyList(Map.class).returnResult().getResponseBody();
        for (var changeset : open) send(HttpMethod.POST, "/api/changesets/" + changeset.get("id") + "/discard", Map.of()).expectStatus().isOk();
    }

    // --- In the changeset, not live ---

    @Test
    void aCategoryMadeRenamedOrDeletedInTheChangeset_leavesLiveAlone() {
        CategoryRecord renamed = live("Renamed");
        CategoryRecord deleted = live("Deleted");

        UUID made = create("Made");
        save(renamed.id(), "Renamed again").expectStatus().isOk();
        delete(deleted.id()).expectStatus().isNoContent();

        assertThat(changesetNames()).contains("Made", "Renamed again").doesNotContain("Renamed", "Deleted");
        assertThat(liveNames()).contains("Renamed", "Deleted").doesNotContain("Made", "Renamed again");
        assertThat(changeKinds()).containsEntry(made.toString(), "CREATED").containsEntry(renamed.id().toString(), "UPDATED")
                .containsEntry(deleted.id().toString(), "DELETED");
    }

    @Test
    void applying_putsTheChangesInLive_keepingANewCategorysId() {
        CategoryRecord renamed = live("Before");
        CategoryRecord deleted = live("Going");
        UUID made = create("Arrived");
        save(renamed.id(), "After").expectStatus().isOk();
        delete(deleted.id()).expectStatus().isNoContent();

        send(HttpMethod.POST, "/api/changesets/" + changesetId + "/apply", Map.of()).expectStatus().isOk();

        assertThat(liveCategories.getCategoryNames(java.util.Set.of(made, renamed.id(), deleted.id())))
                .containsEntry(made, "Arrived").containsEntry(renamed.id(), "After").doesNotContainKey(deleted.id());
    }

    // --- Rules ---

    @Test
    void aNewCategory_needsAName_aKnownScopeKind_aScope_andAFreeName() {
        String taken = live("Taken").name();
        create(" ", "ITEM_TYPE", fixture.productTypeId()).expectStatus().isBadRequest();
        create("Restricted", "PROPERTY", fixture.productTypeId()).expectStatus().isBadRequest();
        create("Restricted", "ITEM_TYPE", null).expectStatus().isBadRequest();
        create(taken, "ITEM_TYPE", fixture.productTypeId()).expectStatus().isBadRequest();
    }

    @Test
    void renaming_needsAName_andACategoryTheChangesetHas() {
        CategoryRecord category = live("Named");
        save(category.id(), " ").expectStatus().isBadRequest();
        send(HttpMethod.PUT, categories() + "/" + UUID.randomUUID(), Map.of("name", "Other", "version", "l0")).expectStatus().isNotFound();
    }

    // A role in the changeset may name a category the changeset makes, and the category can't then be deleted there.
    @Test
    void aRoleInTheChangeset_mayNameACategoryItMakes_whichCantThenBeDeleted() {
        UUID made = create("For the role");
        send(HttpMethod.POST, "/api/changesets/" + changesetId + "/roles", Map.of("itemTypeId", fixture.productTypeId(), "name", "Uses it",
                "kind", "VIEWER", "categoryIds", List.of(made))).expectStatus().isCreated();

        delete(made).expectStatus().isBadRequest().expectBody(String.class).value(b -> assertThat(b).contains("'Uses it'"));
    }

    @Test
    void aCategoryALiveRoleNames_cantBeDeletedInTheChangeset() {
        CategoryRecord category = live("Held");
        roles.viewer(fixture.productTypeId()).categories(category.id()).create();

        delete(category.id()).expectStatus().isBadRequest();
    }

    // --- Versions ---

    @Test
    void twoSavesFromTheSameVersion_clash_butDifferentCategoriesDont() {
        CategoryRecord one = live("One");
        CategoryRecord two = live("Two");
        String version = version(one.id());

        send(HttpMethod.PUT, categories() + "/" + one.id(), Map.of("name", "One A", "version", version)).expectStatus().isOk();
        send(HttpMethod.PUT, categories() + "/" + one.id(), Map.of("name", "One B", "version", version)).expectStatus().isEqualTo(409);
        save(two.id(), "Two A").expectStatus().isOk();
    }

    // --- Against live ---

    @Test
    void liveRenamingACategoryTheChangesetRenamed_isAConflict_settledByKeepingTheChangesets() {
        CategoryRecord category = live("Original");
        save(category.id(), "Changeset's").expectStatus().isOk();

        accessService.updateCategory(category.id(), "Live's", null);

        Map<String, Object> change = categoryChange(category.id());
        assertThat(reasonKinds(change)).containsExactly("CONFLICT");
        send(HttpMethod.POST, "/api/changesets/" + changesetId + "/apply", Map.of()).expectStatus().isEqualTo(409);

        send(HttpMethod.POST, "/api/changesets/" + changesetId + "/reconcile-override",
                Map.of("categoryId", category.id(), "resolution", "KEEP", "version", change.get("version"))).expectStatus().isOk();
        assertThat(reasonKinds(categoryChange(category.id()))).isEmpty();
        send(HttpMethod.POST, "/api/changesets/" + changesetId + "/apply", Map.of()).expectStatus().isOk();
        assertThat(liveCategories.getCategoryNames(java.util.Set.of(category.id()))).containsEntry(category.id(), "Changeset's");
    }

    @Test
    void aCategoryDeletedInLive_thatTheChangesetRenames_isGone_andCanOnlyBeAbandoned() {
        CategoryRecord category = live("Doomed");
        save(category.id(), "Saved").expectStatus().isOk();

        accessService.deleteCategory(category.id());

        assertThat(reasonKinds(categoryChange(category.id()))).containsExactly("CATEGORY_GONE");
    }

    // --- Helpers ---

    private String categories() {
        return "/api/changesets/" + changesetId + "/categories";
    }

    private CategoryRecord live(String name) {
        return accessService.createCategory(name + " " + UUID.randomUUID().toString().substring(0, 6), null, "ITEM_TYPE", fixture.productTypeId());
    }

    private UUID create(String name) {
        return UUID.fromString((String) create(name, "ITEM_TYPE", fixture.productTypeId()).expectStatus().isCreated()
                .expectBody(Map.class).returnResult().getResponseBody().get("id"));
    }

    private WebTestClient.ResponseSpec create(String name, String scopeKind, UUID scopeId) {
        Map<String, Object> body = new java.util.HashMap<>();
        body.put("name", name);
        body.put("scopeKind", scopeKind);
        body.put("scopeId", scopeId);
        return send(HttpMethod.POST, categories(), body);
    }

    private String version(UUID categoryId) {
        return (String) send(HttpMethod.GET, categories() + "/" + categoryId, null).expectStatus().isOk().expectBody(Map.class)
                .returnResult().getResponseBody().get("version");
    }

    // Renames the category as read, with the version it was read at.
    private WebTestClient.ResponseSpec save(UUID categoryId, String name) {
        return send(HttpMethod.PUT, categories() + "/" + categoryId, Map.of("name", name, "version", version(categoryId)));
    }

    private WebTestClient.ResponseSpec delete(UUID categoryId) {
        return send(HttpMethod.DELETE, categories() + "/" + categoryId, Map.of("version", version(categoryId)));
    }

    @SuppressWarnings("unchecked")
    private List<String> changesetNames() {
        return ((List<Map<String, Object>>) (List<?>) send(HttpMethod.GET, categories(), null).expectStatus().isOk().expectBodyList(Map.class)
                .returnResult().getResponseBody()).stream().map(c -> (String) c.get("name")).map(n -> n.replaceAll(" \\w{6}$", "")).toList();
    }

    private List<String> liveNames() {
        return liveCategories.getAllCategories().stream().map(CategoryRecord::name).map(n -> n.replaceAll(" \\w{6}$", "")).toList();
    }

    @SuppressWarnings("unchecked")
    private List<Map<String, Object>> categoryChanges() {
        Map<String, Object> changes = send(HttpMethod.GET, "/api/changesets/" + changesetId + "/changes", null).expectStatus().isOk()
                .expectBody(Map.class).returnResult().getResponseBody();
        return (List<Map<String, Object>>) changes.get("categories");
    }

    private Map<String, String> changeKinds() {
        Map<String, String> kinds = new java.util.HashMap<>();
        categoryChanges().forEach(c -> kinds.put((String) c.get("categoryId"), (String) c.get("change")));
        return kinds;
    }

    private Map<String, Object> categoryChange(UUID categoryId) {
        return categoryChanges().stream().filter(c -> c.get("categoryId").equals(categoryId.toString())).findFirst().orElseThrow();
    }

    @SuppressWarnings("unchecked")
    private static List<String> reasonKinds(Map<String, Object> change) {
        return ((List<Map<String, Object>>) change.get("reconcile")).stream().map(r -> (String) r.get("kind")).toList();
    }

    private WebTestClient.ResponseSpec send(HttpMethod method, String uri, Object body) {
        var request = webTestClient.method(method).uri(uri).header(HttpHeaders.AUTHORIZATION, bearerTokenFor(ADMIN));
        return body == null ? request.exchange() : request.bodyValue(body).exchange();
    }
}

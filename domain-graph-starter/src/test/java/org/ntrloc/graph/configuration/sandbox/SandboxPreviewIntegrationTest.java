/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package org.ntrloc.graph.configuration.sandbox;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.ntrloc.graph.AbstractIntegrationTest;
import org.ntrloc.graph.inventory.item.mutation.CoordinatorTestDomainInitializer;
import org.ntrloc.graph.inventory.item.mutation.LedgerRegisterCoordinator;
import org.ntrloc.graph.configuration.access.AccessService;
import org.ntrloc.graph.configuration.access.category.ManualCategoryAssignmentService;
import org.ntrloc.graph.inventory.item.ledger.ItemCreateEntry;
import org.ntrloc.graph.security.identity.user.UserStore;
import org.ntrloc.graph.security.identity.principal.InternalPrincipalResolver;
import org.ntrloc.graph.security.identity.principal.NtrlocPrincipal;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpHeaders;
import org.springframework.test.web.reactive.server.WebTestClient;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

// Reading live's items and schema inside a sandbox, with access as its changeset has it: the user's groups, and the
// roles (docs/ntrloc-changesets-plan.md step 5.3). Joining a group in the changeset gives the user what that group's
// roles give, and a role made there gives what it says, in the sandbox only. Each test has a fresh user and group,
// so nothing granted reaches another test.
class SandboxPreviewIntegrationTest extends AbstractIntegrationTest {

    private static final String ADMIN = "root@example.com";
    private static final String PRODUCT = "CoordinatorTestProduct";

    @Autowired
    private WebTestClient webTestClient;

    @Autowired
    private UserStore userStore;

    @Autowired
    private AccessService accessService;

    @Autowired
    private org.ntrloc.graph.TestRoles roles;

    @Autowired
    private org.ntrloc.graph.configuration.access.group.UserGroupStore userGroupStore;

    @Autowired
    private ManualCategoryAssignmentService categoryAssignmentService;

    @Autowired
    private LedgerRegisterCoordinator coordinator;

    @Autowired
    private InternalPrincipalResolver principals;

    @Autowired
    private CoordinatorTestDomainInitializer fixture;

    private NtrlocPrincipal admin;
    private String changesetId;
    private String sandboxId;
    private UserStore.UserRecord user;
    private UUID category;
    private UUID markedItem;
    private UUID unmarkedItem;

    @BeforeEach
    @SuppressWarnings("unchecked")
    void aSandboxShowingAChangeset_withAFreshUserInvited_andTwoProducts_oneMarked() {
        discardOpenChangesets();
        admin = principals.byId(userStore.findUserByEmail(ADMIN).orElseThrow().id()).orElseThrow();
        changesetId = (String) webTestClient.post().uri("/api/changesets").header(HttpHeaders.AUTHORIZATION, bearerTokenFor(ADMIN))
                .bodyValue(Map.of("name", "Changeset preview test")).exchange().expectStatus().isCreated()
                .expectBody(Map.class).returnResult().getResponseBody().get("id");
        sandboxId = (String) webTestClient.post().uri("/api/sandbox").header(HttpHeaders.AUTHORIZATION, bearerTokenFor(ADMIN))
                .bodyValue(Map.of("name", "Sandbox preview test", "changesetId", changesetId)).exchange().expectStatus().isCreated()
                .expectBody(Map.class).returnResult().getResponseBody().get("id");
        user = userStore.createUser("Preview User", "changeset-preview-" + UUID.randomUUID() + "@example.com", false);
        webTestClient.post().uri("/api/sandbox/" + sandboxId + "/participants").header(HttpHeaders.AUTHORIZATION, bearerTokenFor(ADMIN))
                .bodyValue(Map.of("userId", user.id())).exchange().expectStatus().isNoContent();

        category = accessService.createCategory("changeset-preview-" + UUID.randomUUID(), "", "ITEM_TYPE", fixture.productTypeId()).id();
        markedItem = createProduct();
        unmarkedItem = createProduct();
        categoryAssignmentService.addItemCategory(markedItem, category, admin, "changeset preview test");
    }

    @AfterEach
    @SuppressWarnings("unchecked")
    void discardOpenChangesets() {
        List<Map<String, Object>> sandboxes = (List<Map<String, Object>>) (List<?>) webTestClient.get().uri("/api/sandbox")
                .header(HttpHeaders.AUTHORIZATION, bearerTokenFor(ADMIN)).exchange().expectStatus().isOk()
                .expectBodyList(Map.class).returnResult().getResponseBody();
        for (var open : sandboxes) {
            webTestClient.post().uri("/api/sandbox/" + open.get("id") + "/close").header(HttpHeaders.AUTHORIZATION, bearerTokenFor(ADMIN))
                    .exchange().expectStatus().isOk();
        }
        List<Map<String, Object>> open = (List<Map<String, Object>>) (List<?>) webTestClient.get().uri("/api/changesets")
                .header(HttpHeaders.AUTHORIZATION, bearerTokenFor(ADMIN)).exchange().expectStatus().isOk()
                .expectBodyList(Map.class).returnResult().getResponseBody();
        for (var changeset : open) {
            webTestClient.post().uri("/api/changesets/" + changeset.get("id") + "/discard").header(HttpHeaders.AUTHORIZATION, bearerTokenFor(ADMIN))
                    .exchange().expectStatus().isOk();
        }
    }

    private UUID createProduct() {
        UUID itemId = UUID.randomUUID();
        UUID txn = UUID.randomUUID();
        coordinator.prepare(List.of(new ItemCreateEntry(itemId, fixture.productTypeId(), Map.of(fixture.namePropertyId(), "Widget"), Map.of(), Set.of())),
                txn, admin.id(), OffsetDateTime.now());
        coordinator.commit(txn, UUID.randomUUID());
        return itemId;
    }

    private String live() {
        return "/api";
    }

    // The changeset is attached to the sandbox, so it's changed there.
    private String changeset() {
        return "/api/sandbox/" + sandboxId + "/changeset";
    }

    private String sandbox() {
        return "/api/sandbox/" + sandboxId;
    }

    // A live group holding the given role joins the user in the changeset only.
    private void joinInChangeset(java.util.function.Consumer<UUID> giveRoleTo) {
        UUID group = userGroupStore.createUserGroup("changeset-preview-" + UUID.randomUUID()).id();
        giveRoleTo.accept(group);
        webTestClient.post().uri(changeset() + "/admin/user-groups/" + group + "/members").header(HttpHeaders.AUTHORIZATION, bearerTokenFor(ADMIN))
                .bodyValue(Map.of("userId", user.id(), "version", groupVersion(changeset(), group))).exchange().expectStatus().isOk();
    }

    // The group's version as the changeset has it: what a change to it sends back.
    @SuppressWarnings("unchecked")
    private String groupVersion(String changesetUri, UUID group) {
        List<Map<String, Object>> groups = (List<Map<String, Object>>) (List<?>) webTestClient.get().uri(changesetUri + "/admin/user-groups")
                .header(HttpHeaders.AUTHORIZATION, bearerTokenFor(ADMIN)).exchange().expectStatus().isOk().expectBodyList(Map.class)
                .returnResult().getResponseBody();
        return (String) groups.stream().filter(g -> g.get("id").equals(group.toString())).findFirst().orElseThrow().get("version");
    }


    // Item read through the category (and so the type), for the user -- in the changeset only.
    private void changesetTheUserReadingMarkedProducts() {
        joinInChangeset(group -> roles.viewer(fixture.productTypeId()).categories(category).grantToGroup(group));
    }

    // A request from the admin, acting for the test's user.
    private <S extends WebTestClient.RequestHeadersSpec<?>> S actingFor(S request) {
        request.header(HttpHeaders.AUTHORIZATION, bearerTokenFor(ADMIN)).header("On-Behalf-Of", user.id().toString());
        return request;
    }

    // A role on Product made in the changeset, held by the user: its kind and what it covers, as the role API takes them.
    private void roleInChangeset(Map<String, Object> covers) {
        Map<String, Object> body = new java.util.HashMap<>(covers);
        body.put("itemTypeId", fixture.productTypeId());
        body.put("name", "changeset-preview-" + UUID.randomUUID());
        body.put("assignments", List.of(Map.of("principalType", "USER", "principalId", user.id())));
        webTestClient.post().uri(changeset() + "/roles").header(HttpHeaders.AUTHORIZATION, bearerTokenFor(ADMIN)).bodyValue(body).exchange()
                .expectStatus().isCreated();
    }

    @SuppressWarnings("unchecked")
    private List<Map<String, Object>> createSchemaItemTypes(String base) {
        Map<String, Object> schema = webTestClient.get().uri(base + "/schema/create").header(HttpHeaders.AUTHORIZATION, bearerTokenFor(user.email()))
                .exchange().expectStatus().isOk().expectBody(Map.class).returnResult().getResponseBody();
        return (List<Map<String, Object>>) schema.get("items");
    }

    @SuppressWarnings("unchecked")
    private List<String> schemaItemTypes(String base) {
        Map<String, Object> schema = webTestClient.get().uri(base + "/schema/projection").header(HttpHeaders.AUTHORIZATION, bearerTokenFor(user.email()))
                .exchange().expectStatus().isOk().expectBody(Map.class).returnResult().getResponseBody();
        return ((List<Map<String, Object>>) schema.get("items")).stream().map(i -> (String) i.get("name")).toList();
    }

    private WebTestClient.ResponseSpec products(String base) {
        return webTestClient.post().uri(base + "/projection/collection").header(HttpHeaders.AUTHORIZATION, bearerTokenFor(user.email()))
                .bodyValue(Map.of("itemTypeName", PRODUCT, "limit", 500)).exchange();
    }

    @SuppressWarnings("unchecked")
    private List<String> productIds(String base) {
        Map<String, Object> result = products(base).expectStatus().isOk().expectBody(Map.class).returnResult().getResponseBody();
        return ((List<Map<String, Object>>) result.get("items")).stream().map(i -> (String) i.get("itemId")).toList();
    }

    private WebTestClient.ResponseSpec item(String base, UUID itemId) {
        return webTestClient.post().uri(base + "/projection/item").header(HttpHeaders.AUTHORIZATION, bearerTokenFor(user.email()))
                .bodyValue(Map.of("itemTypeName", PRODUCT, "itemId", itemId)).exchange();
    }

    @Test
    void aSandboxShowingAnUntouchedChangeset_showsTheUserWhatLiveDoes() {
        assertThat(schemaItemTypes(sandbox())).isEqualTo(schemaItemTypes(live())).doesNotContain(PRODUCT);
        products(sandbox()).expectStatus().isNotFound();
        products(live()).expectStatus().isNotFound();
    }

    @Test
    void aTypeTheUserSeesThroughAChangesetGroup_isInTheSandboxsSchema_andNotLives() {
        joinInChangeset(group -> roles.typeVisibleTo(fixture.productTypeId(), "USER_GROUP", group));

        assertThat(schemaItemTypes(sandbox())).contains(PRODUCT);
        assertThat(schemaItemTypes(live())).doesNotContain(PRODUCT);
    }

    @Test
    void itemReadThroughAChangesetGroup_showsTheMarkedItemInTheSandbox_only() {
        changesetTheUserReadingMarkedProducts();

        assertThat(productIds(sandbox())).contains(markedItem.toString()).doesNotContain(unmarkedItem.toString());
        item(sandbox(), markedItem).expectStatus().isOk();
        item(sandbox(), unmarkedItem).expectStatus().isNotFound();

        products(live()).expectStatus().isNotFound();
        item(live(), markedItem).expectStatus().isNotFound();
    }

    @Test
    void aViewerRoleMadeInTheChangeset_showsTheUserTheMarkedItem_inTheSandboxOnly() {
        roleInChangeset(Map.of("kind", "VIEWER", "categoryIds", List.of(category)));

        assertThat(productIds(sandbox())).contains(markedItem.toString()).doesNotContain(unmarkedItem.toString());
        products(live()).expectStatus().isNotFound();
    }

    // What a user may set when creating comes from their creator roles: the changeset's, in its sandbox.
    @Test
    @SuppressWarnings("unchecked")
    void aCreatorRoleMadeInTheChangeset_letsTheUserCreate_withItsPrefill_inTheSandboxOnly() {
        roleInChangeset(Map.of("kind", "CREATOR", "properties", List.of(Map.of("propertyId", fixture.namePropertyId(), "prefill", "Gadget"))));

        Map<String, Object> product = createSchemaItemTypes(sandbox()).stream().filter(i -> PRODUCT.equals(i.get("name"))).findFirst().orElseThrow();
        Map<String, Object> name = ((List<Map<String, Object>>) product.get("properties")).stream()
                .filter(p -> "name".equals(p.get("name"))).findFirst().orElseThrow();
        assertThat(name).containsEntry("prefill", "Gadget");
        assertThat(createSchemaItemTypes(live())).noneMatch(i -> PRODUCT.equals(i.get("name")));
    }

    // An admin acting for the user (On-Behalf-Of, step 5.4) sees the sandbox as the changeset gives it to them.
    @Test
    @SuppressWarnings("unchecked")
    void anAdminActingForTheUser_seesWhatTheChangesetGivesThem_inTheSandboxOnly() {
        roleInChangeset(Map.of("kind", "VIEWER", "categoryIds", List.of(category)));

        Map<String, Object> result = actingFor(webTestClient.post().uri(sandbox() + "/projection/collection"))
                .bodyValue(Map.of("itemTypeName", PRODUCT, "limit", 500)).exchange().expectStatus().isOk()
                .expectBody(Map.class).returnResult().getResponseBody();
        assertThat(((List<Map<String, Object>>) result.get("items")).stream().map(i -> i.get("itemId")))
                .contains(markedItem.toString()).doesNotContain(unmarkedItem.toString());
        actingFor(webTestClient.post().uri(sandbox() + "/projection/item")).bodyValue(Map.of("itemTypeName", PRODUCT, "itemId", unmarkedItem))
                .exchange().expectStatus().isNotFound();
        Map<String, Object> schema = actingFor(webTestClient.get().uri(sandbox() + "/schema/projection")).exchange().expectStatus().isOk()
                .expectBody(Map.class).returnResult().getResponseBody();
        assertThat(((List<Map<String, Object>>) schema.get("items")).stream().map(i -> i.get("name"))).contains(PRODUCT);

        actingFor(webTestClient.post().uri(live() + "/projection/collection")).bodyValue(Map.of("itemTypeName", PRODUCT, "limit", 500))
                .exchange().expectStatus().isNotFound();
    }

    // Only an admin may act for someone else, in a sandbox as in live.
    @Test
    void aParticipantWhoIsntAnAdmin_cantActForSomeoneElse() {
        var other = userStore.createUser("Other", "changeset-preview-" + UUID.randomUUID() + "@example.com", false);

        webTestClient.get().uri(sandbox() + "/schema/projection").header(HttpHeaders.AUTHORIZATION, bearerTokenFor(user.email()))
                .header("On-Behalf-Of", other.id().toString()).exchange().expectStatus().isForbidden();
        webTestClient.post().uri(sandbox() + "/projection/collection").header(HttpHeaders.AUTHORIZATION, bearerTokenFor(user.email()))
                .header("On-Behalf-Of", other.id().toString()).bodyValue(Map.of("itemTypeName", PRODUCT, "limit", 500)).exchange()
                .expectStatus().isForbidden();
    }

    @Test
    void anAdmin_seesEverythingInTheSandbox_asLive() {
        webTestClient.post().uri(sandbox() + "/projection/item").header(HttpHeaders.AUTHORIZATION, bearerTokenFor(ADMIN))
                .bodyValue(Map.of("itemTypeName", PRODUCT, "itemId", unmarkedItem)).exchange().expectStatus().isOk();
    }

    @Test
    void someoneNotInvited_cantTellTheSandboxExists() {
        changesetTheUserReadingMarkedProducts();
        var outsider = userStore.createUser("Outsider", "changeset-preview-" + UUID.randomUUID() + "@example.com", false);

        webTestClient.get().uri(sandbox() + "/schema/projection").header(HttpHeaders.AUTHORIZATION, bearerTokenFor(outsider.email()))
                .exchange().expectStatus().isNotFound();
        webTestClient.post().uri(sandbox() + "/projection/item").header(HttpHeaders.AUTHORIZATION, bearerTokenFor(outsider.email()))
                .bodyValue(Map.of("itemTypeName", PRODUCT, "itemId", markedItem)).exchange().expectStatus().isNotFound();
    }
}

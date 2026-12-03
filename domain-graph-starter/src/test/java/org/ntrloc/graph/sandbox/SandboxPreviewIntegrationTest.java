package org.ntrloc.graph.sandbox;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.ntrloc.graph.AbstractIntegrationTest;
import org.ntrloc.graph.db.coordinator.CoordinatorTestDomainInitializer;
import org.ntrloc.graph.db.coordinator.LedgerRegisterCoordinator;
import org.ntrloc.graph.db.partition.authorization.AccessService;
import org.ntrloc.graph.db.partition.authorization.ManualCategoryAssignmentService;
import org.ntrloc.graph.db.partition.ledger.ItemCreateEntry;
import org.ntrloc.graph.db.partition.security.repository.UserStore;
import org.ntrloc.graph.principal.InternalPrincipalResolver;
import org.ntrloc.graph.principal.NtrlocPrincipal;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpHeaders;
import org.springframework.test.web.reactive.server.WebTestClient;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

// Reading live's items and schema inside a changeset, with the user's groups as the changeset has them: joining a
// group in the changeset gives the user what that group's roles give, in the changeset only (grants themselves
// aren't changeseted, docs/ntrloc-roles-plan.md A.4). Each test has a fresh user and group, so nothing granted
// reaches another test.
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
    private org.ntrloc.graph.db.partition.security.repository.UserGroupStore userGroupStore;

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
    private UserStore.UserRow user;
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

    private String changeset() {
        return "/api/changesets/" + changesetId;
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

    @SuppressWarnings("unchecked")
    private List<String> schemaItemTypes(String base) {
        Map<String, Object> schema = webTestClient.get().uri(base + "/schema").header(HttpHeaders.AUTHORIZATION, bearerTokenFor(user.email()))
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
    void anAdmin_seesEverythingInTheSandbox_asLive() {
        webTestClient.post().uri(sandbox() + "/projection/item").header(HttpHeaders.AUTHORIZATION, bearerTokenFor(ADMIN))
                .bodyValue(Map.of("itemTypeName", PRODUCT, "itemId", unmarkedItem)).exchange().expectStatus().isOk();
    }

    @Test
    void someoneNotInvited_cantTellTheSandboxExists() {
        changesetTheUserReadingMarkedProducts();
        var outsider = userStore.createUser("Outsider", "changeset-preview-" + UUID.randomUUID() + "@example.com", false);

        webTestClient.get().uri(sandbox() + "/schema").header(HttpHeaders.AUTHORIZATION, bearerTokenFor(outsider.email()))
                .exchange().expectStatus().isNotFound();
        webTestClient.post().uri(sandbox() + "/projection/item").header(HttpHeaders.AUTHORIZATION, bearerTokenFor(outsider.email()))
                .bodyValue(Map.of("itemTypeName", PRODUCT, "itemId", markedItem)).exchange().expectStatus().isNotFound();
    }
}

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
import org.ntrloc.graph.configuration.access.lang.AddCategories;
import org.ntrloc.graph.configuration.access.lang.Condition;
import org.ntrloc.graph.configuration.access.lang.End;
import org.ntrloc.graph.configuration.access.lang.Gate;
import org.ntrloc.graph.configuration.access.lang.Pipeline;
import org.ntrloc.graph.configuration.access.lang.Route;
import org.ntrloc.graph.configuration.access.lang.Self;
import org.ntrloc.graph.configuration.access.lang.Start;
import org.ntrloc.graph.configuration.access.lang.StepToProperty;
import org.ntrloc.graph.configuration.access.lang.predicate.StringEqualsPredicate;
import org.ntrloc.graph.runtime.background.BackgroundWorker;
import org.ntrloc.graph.inventory.item.mutation.CoordinatorTestDomainInitializer;
import org.ntrloc.graph.inventory.item.mutation.LedgerRegisterCoordinator;
import org.ntrloc.graph.configuration.access.AccessService;
import org.ntrloc.graph.configuration.access.pipeline.CategoryDecisionPipelineStoreReader;
import org.ntrloc.graph.inventory.item.ledger.ItemCreateEntry;
import org.ntrloc.graph.inventory.item.ledger.ItemUpdateEntry;
import org.ntrloc.graph.inventory.item.ledger.LedgerEntry;
import org.ntrloc.graph.inventory.item.RegisterStoreReader;
import org.ntrloc.graph.configuration.schema.type.SchemaService;
import org.ntrloc.graph.configuration.schema.mutation.CreateTraitDefinitionMutation;
import org.ntrloc.graph.configuration.schema.mutation.ImplementTraitMutation;
import org.ntrloc.graph.security.identity.user.UserStore;
import org.ntrloc.graph.security.identity.principal.InternalPrincipalResolver;
import org.ntrloc.graph.security.identity.principal.NtrlocPrincipal;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.web.reactive.server.WebTestClient;

import java.time.Duration;
import java.time.OffsetDateTime;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

// A sandbox's own item categories (docs/ntrloc-changesets-plan.md step 5.7). Each test has a new "red" category no
// pipeline gives in live, and a new user who may read Products through it, so in live they see none. The sandbox's
// changeset gives red to red Products (earlier tests' too), so in the sandbox they see those, and live's register
// stays as it was.
class SandboxCategoriesIntegrationTest extends AbstractIntegrationTest {

    private static final String ADMIN = "root@example.com";
    private static final String PRODUCT = "CoordinatorTestProduct";
    private static final Duration WORKED_OUT = Duration.ofSeconds(60);

    @Autowired
    private WebTestClient webTestClient;

    @Autowired
    private CoordinatorTestDomainInitializer fixture;

    @Autowired
    private AccessService accessService;

    @Autowired
    private ManualCategoryAssignmentService categoryAssignment;

    @Autowired
    private TestRoles roles;

    @Autowired
    private LedgerRegisterCoordinator coordinator;

    @Autowired
    private RegisterStoreReader register;

    @Autowired
    private CategoryDecisionPipelineStoreReader livePipelines;

    @Autowired
    private SchemaService schemaService;

    @Autowired
    private UserStore userStore;

    @Autowired
    private InternalPrincipalResolver principals;

    @Autowired
    private BackgroundWorker worker;

    @Autowired
    private JdbcClient jdbc;

    private NtrlocPrincipal admin;
    private UserStore.UserRecord user;
    private UUID red;
    private String redName;
    private String sandboxId;
    private UUID redProduct;
    private UUID blueProduct;

    @BeforeEach
    @SuppressWarnings("unchecked")
    void aUserWhoReadsRedProducts_aRedAndABlueProduct_andASandbox() {
        closeSandboxesAndDiscardChangesets();
        admin = principals.byId(userStore.findUserByEmail(ADMIN).orElseThrow().id()).orElseThrow();
        redName = "Red " + UUID.randomUUID();
        red = accessService.createCategory(redName, null, "ITEM_TYPE", fixture.productTypeId()).id();
        user = userStore.createUser("Sandbox Reader", "sandbox-categories-" + UUID.randomUUID() + "@example.com", false);
        roles.viewer(fixture.productTypeId()).categories(red).grantToUser(user.id());
        redProduct = createProduct("red");
        blueProduct = createProduct("blue");

        String changesetId = (String) send(HttpMethod.POST, "/api/changesets", Map.of("name", "Sandbox categories")).expectStatus().isCreated()
                .expectBody(Map.class).returnResult().getResponseBody().get("id");
        sandboxId = (String) send(HttpMethod.POST, "/api/sandbox", Map.of("name", "Sandbox categories", "changesetId", changesetId))
                .expectStatus().isCreated().expectBody(Map.class).returnResult().getResponseBody().get("id");
        send(HttpMethod.POST, sandbox() + "/participants", Map.of("userId", user.id())).expectStatus().isNoContent();
    }

    @AfterEach
    @SuppressWarnings("unchecked")
    void closeSandboxesAndDiscardChangesets() {
        worker.start();
        List<Map<String, Object>> sandboxes = (List<Map<String, Object>>) (List<?>) send(HttpMethod.GET, "/api/sandbox", null).expectStatus().isOk()
                .expectBodyList(Map.class).returnResult().getResponseBody();
        for (var open : sandboxes) send(HttpMethod.POST, "/api/sandbox/" + open.get("id") + "/close", null).expectStatus().isOk();
        List<Map<String, Object>> changesets = (List<Map<String, Object>>) (List<?>) send(HttpMethod.GET, "/api/changesets", null).expectStatus().isOk()
                .expectBodyList(Map.class).returnResult().getResponseBody();
        for (var open : changesets) send(HttpMethod.POST, "/api/changesets/" + open.get("id") + "/discard", Map.of()).expectStatus().isOk();
    }

    @Test
    void aChangesetsPipeline_givesItemsTheirCategories_inTheSandboxOnly() {
        savePipelineInSandbox(colorIs("red", red));
        awaitWorkedOut();

        assertThat(productIdsFor(sandbox())).contains(redProduct.toString()).doesNotContain(blueProduct.toString());
        item(sandbox(), redProduct).expectStatus().isOk();
        item(sandbox(), blueProduct).expectStatus().isNotFound();

        assertThat(productIdsFor("/api")).isEmpty();
        item("/api", redProduct).expectStatus().isNotFound();
        assertThat(register.getCategoryIdsForItem(redProduct)).doesNotContain(red);
    }

    @Test
    void aLiveEdit_isTakenIn() {
        savePipelineInSandbox(colorIs("red", red));
        awaitWorkedOut();

        update(blueProduct, "red");
        update(redProduct, "blue");

        await().atMost(WORKED_OUT).until(() -> productIdsFor(sandbox()).contains(blueProduct.toString())
                && !productIdsFor(sandbox()).contains(redProduct.toString()));
        assertThat(productIdsFor("/api")).isEmpty();
    }

    @Test
    @SuppressWarnings("unchecked")
    void aCategoryMadeInTheChangeset_isGivenAndNamed_inTheSandbox() {
        String greenName = "Green " + UUID.randomUUID();
        UUID green = UUID.fromString((String) send(HttpMethod.POST, changeset() + "/categories",
                Map.of("name", greenName, "scopeKind", "ITEM_TYPE", "scopeId", fixture.productTypeId())).expectStatus().isCreated()
                .expectBody(Map.class).returnResult().getResponseBody().get("id"));

        savePipelineInSandbox(colorIs("red", green));
        awaitWorkedOut();

        Map<String, Object> item = send(HttpMethod.POST, sandbox() + "/projection/item", Map.of("itemTypeName", PRODUCT, "itemId", redProduct))
                .expectStatus().isOk().expectBody(Map.class).returnResult().getResponseBody();
        assertThat((List<String>) item.get("categories")).contains(greenName);
    }

    // A trait both types implement: Product's categories are the sandbox's, Contributor's live's, in one query.
    @Test
    void aTraitQuery_overATypeTheSandboxHolds_andOneItDoesnt() {
        String traitName = "Catalogued " + UUID.randomUUID();
        schemaService.applyMutations(List.of(new CreateTraitDefinitionMutation(traitName, "d", List.of())));
        UUID trait = schemaService.getAdminSchema().traits().stream().filter(t -> t.name().equals(traitName)).findFirst().orElseThrow().id();
        schemaService.applyMutations(List.of(new ImplementTraitMutation(fixture.productTypeId(), trait),
                new ImplementTraitMutation(fixture.contributorTypeId(), trait)));
        String creditedName = "Credited " + UUID.randomUUID();
        UUID credited = accessService.createCategory(creditedName, null, "ITEM_TYPE", fixture.contributorTypeId()).id();
        UUID contributor = createContributor();
        categoryAssignment.addItemCategory(contributor, credited, admin, "sandbox categories test");
        UUID uncredited = createContributor();

        savePipelineInSandbox(colorIs("red", red));
        awaitWorkedOut();

        assertThat(idsOf(sandbox(), Map.of("traitName", traitName, "categories", List.of(redName, creditedName), "limit", 100)))
                .contains(redProduct.toString(), contributor.toString()).doesNotContain(blueProduct.toString(), uncredited.toString());
        assertThat(idsOf("/api", Map.of("traitName", traitName, "categories", List.of(redName, creditedName), "limit", 100)))
                .containsExactly(contributor.toString());
    }

    @Test
    void aTypeTheChangesetNoLongerChanges_readsLivesCategoriesAgain() {
        savePipelineInSandbox(colorIs("red", red));
        awaitWorkedOut();

        savePipelineInSandbox(livePipelines.findByItemTypeId(fixture.productTypeId()).orElseThrow().pipeline());

        await().atMost(WORKED_OUT).until(() -> rowsHeld() == 0);
        assertThat(productIdsFor(sandbox())).isEmpty();
    }

    @Test
    void closingTheSandbox_dropsItsCategories() {
        savePipelineInSandbox(colorIs("red", red));
        awaitWorkedOut();
        assertThat(rowsHeld()).isPositive();

        send(HttpMethod.POST, sandbox() + "/close", null).expectStatus().isOk();

        await().atMost(WORKED_OUT).until(() -> rowsHeld() == 0);
    }

    @Test
    @SuppressWarnings("unchecked")
    void whileItsWorkingOut_operationsListsTheSandbox() {
        worker.stop();

        savePipelineInSandbox(colorIs("red", red));

        List<Map<String, Object>> work = (List<Map<String, Object>>) send(HttpMethod.GET, "/api/admin/operations/background-work", null)
                .expectStatus().isOk().expectBody(Map.class).returnResult().getResponseBody().get("work");
        Map<String, Object> listed = work.stream().filter(w -> "sandbox-categories".equals(w.get("kind")) && sandboxId.equals(w.get("scope")))
                .findFirst().orElseThrow();
        assertThat((List<Map<String, Object>>) listed.get("types")).singleElement()
                .satisfies(t -> assertThat(t).containsEntry("itemTypeName", PRODUCT).containsEntry("starting", true));

        worker.start();
        awaitWorkedOut();
    }

    // --- Helpers ---

    private String sandbox() {
        return "/api/sandbox/" + sandboxId;
    }

    private String changeset() {
        return sandbox() + "/changeset";
    }

    @SuppressWarnings("unchecked")
    private void savePipelineInSandbox(Pipeline pipeline) {
        String uri = changeset() + "/pipelines/by-item-type/" + fixture.productTypeId();
        Object version = send(HttpMethod.GET, uri, null).expectStatus().isOk().expectBody(Map.class).returnResult().getResponseBody().get("version");
        Map<String, Object> body = new HashMap<>();
        body.put("pipeline", pipeline);
        body.put("version", version);
        send(HttpMethod.PUT, uri, body).expectStatus().isOk();
    }

    @SuppressWarnings("unchecked")
    private void awaitWorkedOut() {
        await().atMost(WORKED_OUT).until(() -> {
            Map<String, Object> status = send(HttpMethod.GET, sandbox() + "/categories/status", null).expectStatus().isOk().expectBody(Map.class)
                    .returnResult().getResponseBody();
            return !((List<?>) status.get("types")).isEmpty() && Boolean.FALSE.equals(status.get("evaluating"));
        });
    }

    private long rowsHeld() {
        return jdbc.sql("SELECT COUNT(*) FROM sandbox_item_category WHERE sandbox_id = :sandbox").param("sandbox", UUID.fromString(sandboxId))
                .query(Long.class).single();
    }

    // The test's user's Products, through `base` (live's /api, or the sandbox's).
    private List<String> productIdsFor(String base) {
        return idsOf(base, Map.of("itemTypeName", PRODUCT, "limit", 500), user.email());
    }

    private List<String> idsOf(String base, Map<String, Object> spec) {
        return idsOf(base, spec, ADMIN);
    }

    @SuppressWarnings("unchecked")
    private List<String> idsOf(String base, Map<String, Object> spec, String who) {
        Map<String, Object> result = webTestClient.post().uri(base + "/projection/collection").header(HttpHeaders.AUTHORIZATION, bearerTokenFor(who))
                .bodyValue(spec).exchange().expectStatus().isOk().expectBody(Map.class).returnResult().getResponseBody();
        return ((List<Map<String, Object>>) result.get("items")).stream().map(i -> (String) i.get("itemId")).toList();
    }

    private WebTestClient.ResponseSpec item(String base, UUID itemId) {
        return webTestClient.post().uri(base + "/projection/item").header(HttpHeaders.AUTHORIZATION, bearerTokenFor(user.email()))
                .bodyValue(Map.of("itemTypeName", PRODUCT, "itemId", itemId)).exchange();
    }

    // Start -> Add(categoryId, when color is value) -> End.
    private Pipeline colorIs(String value, UUID categoryId) {
        Condition gate = new Condition(UUID.randomUUID(), new StepToProperty(fixture.colorPropertyId(), false, new Self()),
                new StringEqualsPredicate(null, value));
        AddCategories add = new AddCategories(UUID.randomUUID(), Gate.of(gate.id()), List.of(categoryId));
        Start start = new Start(UUID.randomUUID());
        End end = new End(UUID.randomUUID());
        return new Pipeline(UUID.randomUUID(), List.of(gate), List.of(add), start, end, List.of(
                new Route(start.id(), List.of(add.id())), new Route(add.id(), List.of(end.id()))));
    }

    private UUID createProduct(String color) {
        UUID itemId = UUID.randomUUID();
        write(new ItemCreateEntry(itemId, fixture.productTypeId(), Map.of(fixture.colorPropertyId(), color), Map.of(), Set.of()));
        return itemId;
    }

    private UUID createContributor() {
        UUID itemId = UUID.randomUUID();
        write(new ItemCreateEntry(itemId, fixture.contributorTypeId(), Map.of(fixture.contributorNamePropertyId(), "Someone"), Map.of(), Set.of()));
        return itemId;
    }

    private void update(UUID itemId, String color) {
        write(new ItemUpdateEntry(itemId, Map.of(fixture.colorPropertyId(), color), Map.of(), Set.of(), Set.of(), Set.of()));
    }

    private void write(LedgerEntry entry) {
        UUID txn = UUID.randomUUID();
        coordinator.prepare(List.of(entry), txn, admin.id(), OffsetDateTime.now());
        coordinator.commit(txn, UUID.randomUUID());
    }

    private WebTestClient.ResponseSpec send(HttpMethod method, String uri, Object body) {
        var request = webTestClient.method(method).uri(uri).header(HttpHeaders.AUTHORIZATION, bearerTokenFor(ADMIN));
        return body == null ? request.exchange() : request.bodyValue(body).exchange();
    }
}

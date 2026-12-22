package org.ntrloc.graph.configuration.access.category;

import org.ntrloc.graph.runtime.background.BackgroundWorker;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.ntrloc.graph.AbstractIntegrationTest;
import org.ntrloc.graph.configuration.access.lang.predicate.AddCategories;
import org.ntrloc.graph.configuration.access.lang.predicate.Condition;
import org.ntrloc.graph.configuration.access.lang.predicate.End;
import org.ntrloc.graph.configuration.access.lang.predicate.Gate;
import org.ntrloc.graph.configuration.access.lang.predicate.Pipeline;
import org.ntrloc.graph.configuration.access.lang.predicate.PipelineLayout;
import org.ntrloc.graph.configuration.access.lang.predicate.Route;
import org.ntrloc.graph.configuration.access.lang.predicate.Self;
import org.ntrloc.graph.configuration.access.lang.predicate.Start;
import org.ntrloc.graph.configuration.access.lang.predicate.StepToProperty;
import org.ntrloc.graph.configuration.access.lang.predicate.StringEqualsPredicate;
import org.ntrloc.graph.inventory.item.mutation.CoordinatorTestDomainInitializer;
import org.ntrloc.graph.inventory.item.mutation.LedgerRegisterCoordinator;
import org.ntrloc.graph.configuration.access.AccessService;
import org.ntrloc.graph.inventory.item.ledger.ItemCreateEntry;
import org.ntrloc.graph.inventory.item.ledger.ItemUpdateEntry;
import org.ntrloc.graph.inventory.item.ledger.LedgerEntryRecord;
import org.ntrloc.graph.inventory.item.ledger.LedgerStoreReader;
import org.ntrloc.graph.inventory.item.RegisterStoreReader;
import org.ntrloc.graph.security.identity.user.UserStore;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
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

// Applying a pipeline change recalculates the type's existing items in live, in the background
// (docs/ntrloc-changesets-plan.md step 5.6), and the Operations screen shows the pass while it runs.
class BackgroundRecalculationIntegrationTest extends AbstractIntegrationTest {

    private static final String ADMIN = "root@example.com";
    private static final Duration PASS = Duration.ofSeconds(30);

    @Autowired
    private WebTestClient webTestClient;

    @Autowired
    private CoordinatorTestDomainInitializer fixture;

    @Autowired
    private AccessService accessService;

    @Autowired
    private LedgerRegisterCoordinator coordinator;

    @Autowired
    private RegisterStoreReader register;

    @Autowired
    private LedgerStoreReader ledger;

    @Autowired
    private UserStore userStore;

    @Autowired
    private BackgroundWorker worker;

    private UUID red;
    private UUID maker;

    @BeforeEach
    void aCategoryAndAMaker() {
        red = accessService.createCategory("Red " + UUID.randomUUID(), null, "ITEM_TYPE", fixture.productTypeId()).id();
        maker = userStore.createUser("Maker", "recalc-" + UUID.randomUUID() + "@example.com", true).id();
    }

    @AfterEach
    void workerRunning() {
        worker.start();
        await().atMost(PASS).until(() -> work("category-recalculation").isEmpty());
    }

    @Test
    void applyingAPipelineChange_movesTheTypesExistingItems() {
        UUID redOne = createProduct("red");
        UUID redTwo = createProduct("red");
        UUID blue = createProduct("blue");

        applyPipeline(colorIs("red", red));

        await().atMost(PASS).until(() -> register.getCategoryIdsForItem(redOne).contains(red) && register.getCategoryIdsForItem(redTwo).contains(red));
        assertThat(register.getCategoryIdsForItem(blue)).doesNotContain(red);
    }

    @Test
    void theRecalculation_isLedgeredAsTheAdminWhoseChangeStartedIt() {
        UUID item = createProduct("red");

        applyPipeline(colorIs("red", red));

        await().atMost(PASS).until(() -> register.getCategoryIdsForItem(item).contains(red));
        LedgerEntryRecord recalculated = ledger.readItemStreamWithMetadata(item).getLast();
        assertThat(recalculated.entry()).isInstanceOfSatisfying(ItemUpdateEntry.class, e -> assertThat(e.properties()).isEmpty());
        assertThat(recalculated.createdBy()).isEqualTo(userStore.findUserByEmail(ADMIN).orElseThrow().id());
    }

    @Test
    @SuppressWarnings("unchecked")
    void whileAPassIsUnderWay_operationsListsIt_andWhatsLeft() {
        createProduct("red");
        createProduct("blue");
        worker.stop();

        applyPipeline(colorIs("red", red));

        Map<String, Object> pass = work("category-recalculation").stream()
                .filter(p -> fixture.productTypeId().toString().equals(p.get("itemTypeId"))).findFirst().orElseThrow();
        assertThat(pass).containsEntry("itemsDone", 0).containsEntry("requestedBy", userStore.findUserByEmail(ADMIN).orElseThrow().displayName());
        assertThat((Integer) pass.get("itemsLeft")).isEqualTo(pass.get("itemsTotal")).isGreaterThanOrEqualTo(2);
        assertThat(pass).containsEntry("done", 0).containsEntry("total", pass.get("itemsTotal"))
                .containsEntry("label", "Recalculating the categories of " + pass.get("itemTypeName") + " items");

        worker.start();

        await().atMost(PASS).until(() -> work("category-recalculation").isEmpty());
    }

    @Test
    void aChangeToTheLayoutAlone_startsNoPass() {
        Pipeline pipeline = colorIs("red", red);
        applyPipeline(pipeline);
        await().atMost(PASS).until(() -> work("category-recalculation").isEmpty());
        worker.stop();

        applyPipeline(pipeline, new PipelineLayout(Map.of(pipeline.start().id().toString(), new org.ntrloc.graph.configuration.access.lang.predicate.Point(40, 40)), Map.of()));

        assertThat(work("category-recalculation")).isEmpty();
    }

    // --- Helpers ---

    private void applyPipeline(Pipeline pipeline) {
        applyPipeline(pipeline, new PipelineLayout(Map.of(), Map.of()));
    }

    // Through a changeset, as pipelines change in live.
    @SuppressWarnings("unchecked")
    private void applyPipeline(Pipeline pipeline, PipelineLayout layout) {
        String changesetId = (String) send(HttpMethod.POST, "/api/changesets", Map.of("name", "Recalculation " + UUID.randomUUID()))
                .expectStatus().isCreated().expectBody(Map.class).returnResult().getResponseBody().get("id");
        String uri = "/api/changesets/" + changesetId + "/pipelines/by-item-type/" + fixture.productTypeId();
        Object version = send(HttpMethod.GET, uri, null).expectStatus().isOk().expectBody(Map.class).returnResult().getResponseBody().get("version");
        Map<String, Object> body = new HashMap<>();
        body.put("pipeline", pipeline);
        body.put("layout", layout);
        body.put("version", version);
        send(HttpMethod.PUT, uri, body).expectStatus().isOk();
        send(HttpMethod.POST, "/api/changesets/" + changesetId + "/apply", Map.of()).expectStatus().isOk();
    }

    // The Background work card's work of one kind.
    @SuppressWarnings("unchecked")
    private List<Map<String, Object>> work(String kind) {
        List<Map<String, Object>> work = (List<Map<String, Object>>) send(HttpMethod.GET, "/api/admin/operations/background-work", null)
                .expectStatus().isOk().expectBody(Map.class).returnResult().getResponseBody().get("work");
        return work.stream().filter(w -> kind.equals(w.get("kind"))).toList();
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
        UUID txn = UUID.randomUUID();
        coordinator.prepare(List.of(new ItemCreateEntry(itemId, fixture.productTypeId(), Map.of(fixture.colorPropertyId(), color),
                Map.of(), Set.of())), txn, maker, OffsetDateTime.now());
        coordinator.commit(txn, UUID.randomUUID());
        return itemId;
    }

    private WebTestClient.ResponseSpec send(HttpMethod method, String uri, Object body) {
        var request = webTestClient.method(method).uri(uri).header(HttpHeaders.AUTHORIZATION, bearerTokenFor(ADMIN));
        return body == null ? request.exchange() : request.bodyValue(body).exchange();
    }
}

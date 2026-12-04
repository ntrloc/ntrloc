package org.ntrloc.graph.background;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.ntrloc.graph.AbstractIntegrationTest;
import org.ntrloc.graph.access.AddCategories;
import org.ntrloc.graph.access.Condition;
import org.ntrloc.graph.access.End;
import org.ntrloc.graph.access.Gate;
import org.ntrloc.graph.access.Pipeline;
import org.ntrloc.graph.access.PipelineLayout;
import org.ntrloc.graph.access.Route;
import org.ntrloc.graph.access.Self;
import org.ntrloc.graph.access.Start;
import org.ntrloc.graph.access.StepToProperty;
import org.ntrloc.graph.access.StringEqualsPredicate;
import org.ntrloc.graph.db.coordinator.CoordinatorTestDomainInitializer;
import org.ntrloc.graph.db.coordinator.LedgerRegisterCoordinator;
import org.ntrloc.graph.db.partition.authorization.AccessService;
import org.ntrloc.graph.db.partition.ledger.ItemCreateEntry;
import org.ntrloc.graph.db.partition.ledger.ItemUpdateEntry;
import org.ntrloc.graph.db.partition.ledger.LedgerEntryRecord;
import org.ntrloc.graph.db.partition.ledger.LedgerStoreReader;
import org.ntrloc.graph.db.partition.register.RegisterStoreReader;
import org.ntrloc.graph.db.partition.security.repository.UserStore;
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
        await().atMost(PASS).until(() -> backgroundWork().get("recalculations").isEmpty());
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

        Map<String, Object> pass = backgroundWork().get("recalculations").stream()
                .filter(p -> fixture.productTypeId().toString().equals(p.get("itemTypeId"))).findFirst().orElseThrow();
        assertThat(pass).containsEntry("itemsDone", 0).containsEntry("requestedBy", userStore.findUserByEmail(ADMIN).orElseThrow().displayName());
        assertThat((Integer) pass.get("itemsLeft")).isEqualTo(pass.get("itemsTotal")).isGreaterThanOrEqualTo(2);

        worker.start();

        await().atMost(PASS).until(() -> backgroundWork().get("recalculations").isEmpty());
    }

    @Test
    void aChangeToTheLayoutAlone_startsNoPass() {
        Pipeline pipeline = colorIs("red", red);
        applyPipeline(pipeline);
        await().atMost(PASS).until(() -> backgroundWork().get("recalculations").isEmpty());
        worker.stop();

        applyPipeline(pipeline, new PipelineLayout(Map.of(pipeline.start().id().toString(), new org.ntrloc.graph.access.Point(40, 40)), Map.of()));

        assertThat(backgroundWork().get("recalculations")).isEmpty();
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

    @SuppressWarnings("unchecked")
    private Map<String, List<Map<String, Object>>> backgroundWork() {
        return send(HttpMethod.GET, "/api/admin/operations/background-work", null).expectStatus().isOk().expectBody(Map.class)
                .returnResult().getResponseBody();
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

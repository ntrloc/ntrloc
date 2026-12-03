package org.ntrloc.graph.changeset;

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
import org.ntrloc.graph.access.Point;
import org.ntrloc.graph.access.Route;
import org.ntrloc.graph.access.Select;
import org.ntrloc.graph.access.Self;
import org.ntrloc.graph.access.Start;
import org.ntrloc.graph.access.StepToProperty;
import org.ntrloc.graph.access.StringEqualsPredicate;
import org.ntrloc.graph.changeset.ChangesetPipelineAdminController.PipelineView;
import org.ntrloc.graph.db.coordinator.CoordinatorTestDomainInitializer;
import org.ntrloc.graph.db.coordinator.LedgerRegisterCoordinator;
import org.ntrloc.graph.db.partition.authorization.AccessService;
import org.ntrloc.graph.db.partition.authorization.PipelineService;
import org.ntrloc.graph.db.partition.authorization.repository.CategoryDecisionPipelineStoreReader;
import org.ntrloc.graph.db.partition.ledger.ItemCreateEntry;
import org.ntrloc.graph.db.partition.security.repository.UserStore;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.test.web.reactive.server.WebTestClient;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.node.ArrayNode;
import tools.jackson.databind.node.ObjectNode;

import java.time.OffsetDateTime;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

// Category decision pipelines in changesets (docs/ntrloc-changesets-plan.md Phase 3): an item type's pipeline saved
// whole in a changeset -- graph, layout, enabled -- leaving live alone until it's applied, with the version it was read
// at; the same rules as ever on save, against the changeset's categories; reconciled with live when live changes
// underneath; and, before applying, how many items the changeset's pipeline would categorize differently.
class ChangesetPipelinesIntegrationTest extends AbstractIntegrationTest {

    private static final String ADMIN = "root@example.com";

    @Autowired
    private WebTestClient webTestClient;

    @Autowired
    private CoordinatorTestDomainInitializer fixture;

    @Autowired
    private AccessService accessService;

    @Autowired
    private PipelineService pipelineService;

    @Autowired
    private CategoryDecisionPipelineStoreReader livePipelines;

    @Autowired
    private LedgerRegisterCoordinator coordinator;

    @Autowired
    private UserStore userStore;

    @Autowired
    private ObjectMapper objectMapper;

    @Autowired
    private org.ntrloc.graph.db.partition.authorization.repository.CategoryStoreReader categoryNames;

    private String changesetId;
    private UUID red;

    @BeforeEach
    @SuppressWarnings("unchecked")
    void anOpenChangeset() {
        discardOpenChangesets();
        changesetId = (String) send(HttpMethod.POST, "/api/changesets", Map.of("name", "Pipelines test")).expectStatus().isCreated()
                .expectBody(Map.class).returnResult().getResponseBody().get("id");
        red = accessService.createCategory("Red " + UUID.randomUUID(), null, "ITEM_TYPE", fixture.productTypeId()).id();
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
    void aPipelineSavedInTheChangeset_roundTripsWhole_andLeavesLiveAlone() {
        Pipeline pipeline = colorIs("red", red);
        PipelineLayout layout = new PipelineLayout(Map.of(pipeline.start().id().toString(), new Point(10, 20)), Map.of());

        PipelineView saved = save(pipeline, false, layout).expectStatus().isOk().expectBody(PipelineView.class).returnResult().getResponseBody();

        assertThat(saved.pipeline()).isEqualTo(pipeline);
        assertThat(saved.layout()).isEqualTo(layout);
        assertThat(saved.enabled()).isFalse();
        assertThat(read()).isEqualTo(saved);
        var live = livePipelines.findByItemTypeId(fixture.productTypeId()).orElseThrow();
        assertThat(live.pipeline().carrierBlocks()).isEmpty();
        assertThat(live.enabled()).isTrue();
    }

    @Test
    void applying_putsThePipelineInLive() {
        Pipeline pipeline = colorIs("red", red);
        save(pipeline, false, null).expectStatus().isOk();

        send(HttpMethod.POST, "/api/changesets/" + changesetId + "/apply", Map.of()).expectStatus().isOk();

        var live = livePipelines.findByItemTypeId(fixture.productTypeId()).orElseThrow();
        assertThat(live.pipeline()).isEqualTo(pipeline);
        assertThat(live.enabled()).isFalse();
    }

    // As the editor saves a block it's added: by a refId, everywhere it's mentioned.
    @Test
    void aNewBlocksRefId_becomesItsId_everywhereItsUsed() {
        Pipeline pipeline = colorIs("red", red);
        UUID add = pipeline.carrierBlocks().getFirst().id();
        UUID end = pipeline.end().id();
        ObjectNode json = (ObjectNode) objectMapper.valueToTree(pipeline);
        ((ArrayNode) json.get("carrierBlocks")).addObject().put("type", "ADD_CATEGORIES").put("id", "new-block-1").putPOJO("categoryIds", List.of(red));
        json.putPOJO("routes", List.of(
                Map.of("outputPinId", pipeline.start().id(), "inputPinIds", List.of(add)),
                Map.of("outputPinId", add, "inputPinIds", List.of("new-block-1")),
                Map.of("outputPinId", "new-block-1", "inputPinIds", List.of(end))));

        PipelineView saved = send(HttpMethod.PUT, pipelineUri(), Map.of("pipeline", json, "enabled", true, "version", read().version(),
                "layout", Map.of("positions", Map.of("new-block-1", Map.of("x", 40, "y", 80)), "edgeBends", Map.of())))
                .expectStatus().isOk().expectBody(PipelineView.class).returnResult().getResponseBody();

        UUID newBlock = saved.pipeline().carrierBlocks().get(1).id();
        assertThat(saved.pipeline().routes()).contains(new Route(add, List.of(newBlock)), new Route(newBlock, List.of(end)));
        assertThat(saved.layout().positions()).containsOnlyKeys(newBlock.toString());
    }

    // --- Rules ---

    // The rows of a Select, red and blue; the blue row's output leads nowhere, so its category would never apply.
    @Test
    void aPipelineWithAnOutputLeadingNowhere_cantBeSaved() {
        Condition isRed = colorCondition("red");
        Condition isBlue = colorCondition("blue");
        AddCategories redRow = new AddCategories(UUID.randomUUID(), Gate.of(isRed.id()), List.of(red));
        AddCategories blueRow = new AddCategories(UUID.randomUUID(), Gate.of(isBlue.id()), List.of(red));
        Select select = new Select(UUID.randomUUID(), null, List.of(redRow, blueRow));
        Start start = new Start(UUID.randomUUID());
        End end = new End(UUID.randomUUID());
        Pipeline pipeline = new Pipeline(UUID.randomUUID(), List.of(isRed, isBlue), List.of(select), start, end, List.of(
                new Route(start.id(), List.of(select.id())), new Route(select.id(), List.of(end.id())), new Route(redRow.id(), List.of(end.id()))));

        save(pipeline, true, null).expectStatus().isBadRequest()
                .expectBody(String.class).value(body -> assertThat(body).contains("row 2 of Select " + select.id()));
    }

    @Test
    void aPipeline_mayNameACategoryTheChangesetMakes_butNotOneItDoesntHave() {
        save(colorIs("red", UUID.randomUUID()), true, null).expectStatus().isBadRequest();

        UUID made = UUID.fromString((String) send(HttpMethod.POST, "/api/changesets/" + changesetId + "/categories",
                Map.of("name", "Made " + UUID.randomUUID(), "scopeKind", "ITEM_TYPE", "scopeId", fixture.productTypeId()))
                .expectStatus().isCreated().expectBody(Map.class).returnResult().getResponseBody().get("id"));
        save(colorIs("red", made), true, null).expectStatus().isOk();
    }

    @Test
    void twoSavesFromTheSameVersion_clash() {
        String version = read().version();
        send(HttpMethod.PUT, pipelineUri(), Map.of("pipeline", colorIs("red", red), "enabled", true, "version", version)).expectStatus().isOk();
        send(HttpMethod.PUT, pipelineUri(), Map.of("pipeline", colorIs("blue", red), "enabled", true, "version", version)).expectStatus().isEqualTo(409);
    }

    // --- Against live ---

    @Test
    void liveChangingAPipelineTheChangesetChanged_isAConflict_settledByTakingLives() {
        save(colorIs("red", red), true, null).expectStatus().isOk();
        Pipeline lives = colorIs("blue", red);

        pipelineService.save(fixture.productTypeId(), lives, true, new PipelineLayout(Map.of(), Map.of()));

        Map<String, Object> change = pipelineChange();
        assertThat(reasonKinds(change)).containsExactly("CONFLICT");
        send(HttpMethod.POST, "/api/changesets/" + changesetId + "/reconcile-override",
                Map.of("itemTypeId", fixture.productTypeId(), "resolution", "USE_LIVE", "version", change.get("version"))).expectStatus().isOk();
        assertThat(read().pipeline()).isEqualTo(lives);
    }

    // --- Impact ---

    // Items don't move on apply; the impact says how many the changeset's pipeline would categorize differently.
    @Test
    @SuppressWarnings("unchecked")
    void theImpact_countsTheItemsThePipelineWouldCategorizeDifferently() {
        createProduct("red");
        createProduct("red");
        createProduct("blue");
        save(colorIs("red", red), true, null).expectStatus().isOk();

        Map<String, Object> impact = send(HttpMethod.GET, "/api/changesets/" + changesetId + "/impact", null).expectStatus().isOk()
                .expectBody(Map.class).returnResult().getResponseBody();

        Map<String, Object> items = ((List<Map<String, Object>>) impact.get("items")).getFirst();
        assertThat(items.get("itemTypeId")).isEqualTo(fixture.productTypeId().toString());
        assertThat(items.get("examined")).isEqualTo(3);
        String redName = redName();
        assertThat((List<Map<String, Object>>) items.get("moves")).filteredOn(m -> redName.equals(m.get("category"))).singleElement()
                .satisfies(m -> assertThat(m).containsEntry("gains", 2).containsEntry("losses", 0));
    }

    // --- Helpers ---

    private String redName() {
        return categoryNames.getCategoryNames(Set.of(red)).get(red);
    }

    private String pipelineUri() {
        return "/api/changesets/" + changesetId + "/pipelines/by-item-type/" + fixture.productTypeId();
    }

    private PipelineView read() {
        return send(HttpMethod.GET, pipelineUri(), null).expectStatus().isOk().expectBody(PipelineView.class).returnResult().getResponseBody();
    }

    // Saves the pipeline whole, with the version it was read at.
    private WebTestClient.ResponseSpec save(Pipeline pipeline, boolean enabled, PipelineLayout layout) {
        Map<String, Object> body = new HashMap<>();
        body.put("pipeline", pipeline);
        body.put("enabled", enabled);
        body.put("layout", layout);
        body.put("version", read().version());
        return send(HttpMethod.PUT, pipelineUri(), body);
    }

    private Condition colorCondition(String value) {
        return new Condition(UUID.randomUUID(), new StepToProperty(fixture.colorPropertyId(), false, new Self()), new StringEqualsPredicate(null, value));
    }

    // Start -> Add(categoryId, when color is value) -> End.
    private Pipeline colorIs(String value, UUID categoryId) {
        Condition gate = colorCondition(value);
        AddCategories add = new AddCategories(UUID.randomUUID(), Gate.of(gate.id()), List.of(categoryId));
        Start start = new Start(UUID.randomUUID());
        End end = new End(UUID.randomUUID());
        return new Pipeline(UUID.randomUUID(), List.of(gate), List.of(add), start, end, List.of(
                new Route(start.id(), List.of(add.id())), new Route(add.id(), List.of(end.id()))));
    }

    private void createProduct(String color) {
        UUID creator = userStore.createUser("Maker", "cs-pipelines-" + UUID.randomUUID() + "@example.com", true).id();
        UUID txn = UUID.randomUUID();
        coordinator.prepare(List.of(new ItemCreateEntry(UUID.randomUUID(), fixture.productTypeId(), Map.of(fixture.colorPropertyId(), color),
                Map.of(), Set.of())), txn, creator, OffsetDateTime.now());
        coordinator.commit(txn, UUID.randomUUID());
    }

    @SuppressWarnings("unchecked")
    private Map<String, Object> pipelineChange() {
        Map<String, Object> changes = send(HttpMethod.GET, "/api/changesets/" + changesetId + "/changes", null).expectStatus().isOk()
                .expectBody(Map.class).returnResult().getResponseBody();
        return ((List<Map<String, Object>>) changes.get("pipelines")).getFirst();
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

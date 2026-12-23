/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package org.ntrloc.graph.benchmark;

import java.nio.file.Path;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.function.IntFunction;

import org.junit.jupiter.api.Test;
import org.ntrloc.graph.TestApplication;
import org.ntrloc.graph.TestDatabases;
import org.ntrloc.graph.configuration.access.lang.AddCategories;
import org.ntrloc.graph.configuration.access.lang.Condition;
import org.ntrloc.graph.configuration.access.lang.End;
import org.ntrloc.graph.configuration.access.lang.Gate;
import org.ntrloc.graph.configuration.access.lang.predicate.IsTruePredicate;
import org.ntrloc.graph.configuration.access.lang.Pipeline;
import org.ntrloc.graph.configuration.access.lang.Route;
import org.ntrloc.graph.configuration.access.lang.Self;
import org.ntrloc.graph.configuration.access.lang.Start;
import org.ntrloc.graph.configuration.access.lang.StepToItem;
import org.ntrloc.graph.configuration.access.lang.StepToProperty;
import org.ntrloc.graph.benchmark.BenchmarkResults.Timing;
import org.ntrloc.graph.inventory.item.RegisterStoreReader;
import org.ntrloc.graph.configuration.schema.PropertyCardinality;
import org.ntrloc.graph.configuration.schema.PropertyType;
import org.ntrloc.graph.configuration.schema.PropertyUsage;
import org.ntrloc.graph.configuration.schema.mutation.CreateItemDefinitionMutation;
import org.ntrloc.graph.configuration.schema.mutation.CreateLinkDefinitionMutation;
import org.ntrloc.graph.configuration.schema.mutation.CreatePerspectiveDefinitionMutation;
import org.ntrloc.graph.configuration.schema.mutation.CreatePropertyDefinitionMutation;
import org.ntrloc.graph.configuration.schema.mutation.DefinitionMutation;
import org.ntrloc.graph.security.identity.user.PersonalAccessTokenService;
import org.ntrloc.graph.security.identity.user.UserStore;
import org.ntrloc.graph.inventory.item.mutation.lang.ExistingItemReference;
import org.ntrloc.graph.inventory.item.mutation.lang.ItemCreateMutation;
import org.ntrloc.graph.inventory.item.mutation.lang.ItemMutation;
import org.ntrloc.graph.inventory.item.mutation.lang.ItemUpdateMutation;
import org.ntrloc.graph.inventory.item.mutation.lang.ItemLinkCreateMutation;
import org.ntrloc.graph.inventory.item.mutation.lang.ItemLinkMutation;
import org.ntrloc.graph.inventory.item.mutation.lang.MutationRequest;
import org.ntrloc.graph.inventory.item.mutation.lang.NewItemReference;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import static org.assertj.core.api.Assertions.assertThat;
import static org.ntrloc.graph.benchmark.ProjectionBenchmarkDataset.itemTypeId;
import static org.ntrloc.graph.benchmark.ProjectionBenchmarkDataset.perspectiveId;
import static org.ntrloc.graph.benchmark.ProjectionBenchmarkDataset.propertyId;

// Writes that fan out across links (docs/ntrloc-pipeline-links-plan.md step 5), run with ProjectionBenchmark under
// the `benchmarks` profile. A Cover's pipeline reads its Product's `embargoed`; for each N, a Product with N Covers,
// and three writes to it, through HTTP as an admin:
//
//   embargo toggle   flips `embargoed`: every Cover is decided again, in the same transaction
//   title edit       read by no pipeline: what the preview costs with nothing reached
//   validate toggle  /api/mutation/validate for the flip: the preview alone, nothing written
//
// Options, as -D properties: benchmarks.fanOut.sizes (default 1,10,100,1000), benchmarks.fanOut.warmup /
// .iterations (default 3 / 15), and benchmarks.label / .compareTo / .threshold as ProjectionBenchmark. Results go
// to fan-out/ beside the projection results.
@SpringBootTest(classes = TestApplication.class, webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class FanOutWriteBenchmark {

    private static final String PRODUCT = "FanOutProduct";
    private static final String COVER = "FanOutCover";
    private static final int BATCH_SIZE = 250;

    @DynamicPropertySource
    static void registerDatabase(DynamicPropertyRegistry registry) {
        TestDatabases.registerFresh(registry, "fan_out_benchmark");
    }

    @LocalServerPort
    private int port;

    @Autowired
    private JsonMapper json;

    @Autowired
    private UserStore userStore;

    @Autowired
    private PersonalAccessTokenService tokens;

    @Autowired
    private RegisterStoreReader register;

    private BenchmarkHttp http;
    private String adminToken;

    @Test
    void fanOutWritePerformance() {
        http = new BenchmarkHttp("http://localhost:" + port, json);
        adminToken = tokens.issueForUser(userStore.findUserByEmail("root@example.com").orElseThrow().id(), "fan-out-benchmark", null).rawToken();
        UUID embargoedCover = createSchemaAndPipeline();

        int warmup = Integer.getInteger("benchmarks.fanOut.warmup", 3);
        int iterations = Integer.getInteger("benchmarks.fanOut.iterations", 15);
        List<Integer> sizes = Arrays.stream(System.getProperty("benchmarks.fanOut.sizes", "1,10,100,1000").split(","))
                .map(String::trim).map(Integer::parseInt).toList();

        List<Timing> timings = new ArrayList<>();
        for (int n : sizes) {
            UUID product = createItem(PRODUCT, Map.of("title", "Product", "embargoed", false));
            Set<UUID> covers = createCovers(product, n);
            String scenario = "product with %d covers: ".formatted(n);

            boolean[] embargoed = {false};
            timings.add(time(scenario + "embargo toggle", n, warmup, iterations, _ -> {
                embargoed[0] = !embargoed[0];
                return http.post(adminToken, "/api/mutation", update(product, Map.of("embargoed", embargoed[0])));
            }));
            // Every Cover follows its Product: the last toggle left them all in or all out.
            Map<UUID, Set<UUID>> categories = register.getCategoryIdsForItems(covers);
            assertThat(covers).as(scenario + "covers' categories").hasSize(n).allSatisfy(cover ->
                    assertThat(categories.getOrDefault(cover, Set.of()).contains(embargoedCover)).isEqualTo(embargoed[0]));

            timings.add(time(scenario + "title edit", n, warmup, iterations,
                    i -> http.post(adminToken, "/api/mutation", update(product, Map.of("title", "Product " + i)))));
            timings.add(time(scenario + "validate toggle", n, warmup, iterations, _ -> {
                JsonNode validation = http.post(adminToken, "/api/mutation/validate", update(product, Map.of("embargoed", !embargoed[0])));
                assertThat(validation.get("ready").asBoolean()).as(scenario + "validate ready").isTrue();
                return validation;
            }));
        }
        System.out.print(BenchmarkResults.table(timings));

        Path projection = Path.of(System.getProperty("benchmarks.dir", "../benchmark-results/projection"));
        var results = new BenchmarkResults(projection.resolveSibling("fan-out"), json);
        Path saved = results.save(System.getProperty("benchmarks.label", ""), runInfo(sizes, warmup, iterations), timings);
        System.out.println("Saved " + saved.toAbsolutePath().normalize());
        double threshold = Double.parseDouble(System.getProperty("benchmarks.threshold", "15"));
        results.find(System.getProperty("benchmarks.compareTo", "previous"), saved).ifPresentOrElse(
                baseline -> results.compare(baseline, timings, threshold),
                () -> System.out.println("No earlier fan-out run to compare with."));
    }

    private Timing time(String scenario, long resultCount, int warmup, int iterations, IntFunction<JsonNode> write) {
        for (int i = 0; i < warmup; i++) {
            write.apply(i);
        }
        long[] nanos = new long[iterations];
        for (int i = 0; i < iterations; i++) {
            long started = System.nanoTime();
            write.apply(warmup + i);
            nanos[i] = System.nanoTime() - started;
        }
        return Timing.of(scenario, "admin", resultCount, nanos);
    }

    private static MutationRequest update(UUID itemId, Map<String, Object> properties) {
        return new MutationRequest(List.of(new ItemUpdateMutation(itemId, properties)), List.of());
    }

    // Product (title, embargoed) with any number of Covers, each Cover with exactly one Product; the Cover's pipeline
    // adds "Embargoed cover" while its Product is embargoed. Returns that category.
    private UUID createSchemaAndPipeline() {
        http.postList(adminToken, "/api/admin/schema/mutations", List.<DefinitionMutation>of(
                new CreateItemDefinitionMutation(PRODUCT, "Fan-out benchmark", List.of(property("title", PropertyType.STRING),
                        property("embargoed", PropertyType.BOOLEAN)), null, false, null),
                new CreateItemDefinitionMutation(COVER, "Fan-out benchmark", List.of(property("title", PropertyType.STRING)), null, false, null)),
                DefinitionMutation.class);
        JsonNode schema = http.get(adminToken, "/api/admin/schema");
        http.postList(adminToken, "/api/admin/schema/mutations", List.<DefinitionMutation>of(new CreateLinkDefinitionMutation(List.of(), List.of(
                new CreatePerspectiveDefinitionMutation(itemTypeId(schema, COVER), "product", "Fan-out benchmark", 1, 1),
                new CreatePerspectiveDefinitionMutation(itemTypeId(schema, PRODUCT), "covers", "Fan-out benchmark", 0, null)))),
                DefinitionMutation.class);
        schema = http.get(adminToken, "/api/admin/schema");
        UUID coverType = itemTypeId(schema, COVER);

        String changeset = "/api/changesets/" + http.post(adminToken, "/api/changesets", Map.of("name", "Fan-out")).get("id").asString();
        UUID embargoedCover = UUID.fromString(http.post(adminToken, changeset + "/categories", Map.of(
                "name", "Embargoed cover", "description", "Fan-out benchmark", "scopeKind", "ITEM_TYPE", "scopeId", coverType))
                .get("id").asString());
        Condition productEmbargoed = new Condition(UUID.randomUUID(), new StepToItem(perspectiveId(schema, COVER, "product"), false,
                new StepToProperty(propertyId(schema, PRODUCT, "embargoed"), false, new Self())), new IsTruePredicate(null));
        AddCategories add = new AddCategories(UUID.randomUUID(), Gate.of(productEmbargoed.id()), List.of(embargoedCover));
        Start start = new Start(UUID.randomUUID());
        End end = new End(UUID.randomUUID());
        Pipeline pipeline = new Pipeline(UUID.randomUUID(), List.of(productEmbargoed), List.of(add), start, end,
                List.of(new Route(start.id(), List.of(add.id())), new Route(add.id(), List.of(end.id()))));
        String uri = changeset + "/pipelines/by-item-type/" + coverType;
        Map<String, Object> pipelineUpdate = new HashMap<>();
        pipelineUpdate.put("pipeline", pipeline);
        pipelineUpdate.put("layout", null);
        pipelineUpdate.put("version", http.get(adminToken, uri).get("version").asString());
        http.put(adminToken, uri, pipelineUpdate);
        http.post(adminToken, changeset + "/apply", Map.of());
        return embargoedCover;
    }

    private static CreatePropertyDefinitionMutation property(String name, PropertyType type) {
        return new CreatePropertyDefinitionMutation(name, "Fan-out benchmark", type, PropertyCardinality.SINGLE, PropertyUsage.OPTIONAL, false);
    }

    private UUID createItem(String type, Map<String, Object> properties) {
        JsonNode response = http.post(adminToken, "/api/mutation",
                new MutationRequest(List.of(new ItemCreateMutation("i", type, properties)), List.of()));
        return UUID.fromString(response.get("items").get(0).get("itemId").asString());
    }

    private Set<UUID> createCovers(UUID product, int count) {
        Set<UUID> covers = new LinkedHashSet<>();
        for (int start = 0; start < count; start += BATCH_SIZE) {
            List<ItemMutation> items = new ArrayList<>();
            List<ItemLinkMutation> links = new ArrayList<>();
            for (int i = start; i < Math.min(start + BATCH_SIZE, count); i++) {
                items.add(new ItemCreateMutation("c" + i, COVER, Map.of("title", "Cover " + i)));
                links.add(new ItemLinkCreateMutation(new NewItemReference("c" + i), "product", new ExistingItemReference(product), Map.of()));
            }
            for (JsonNode item : http.post(adminToken, "/api/mutation", new MutationRequest(items, links)).get("items")) {
                covers.add(UUID.fromString(item.get("itemId").asString()));
            }
        }
        return covers;
    }

    private static Map<String, Object> runInfo(List<Integer> sizes, int warmup, int iterations) {
        Map<String, Object> run = new LinkedHashMap<>();
        run.put("startedAt", OffsetDateTime.now().toString());
        run.put("java", Runtime.version().toString());
        run.put("processors", Runtime.getRuntime().availableProcessors());
        run.put("sizes", sizes);
        run.put("warmup", warmup);
        run.put("iterations", iterations);
        return run;
    }
}

/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package org.ntrloc.graph.benchmark;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.ToLongFunction;

import org.junit.jupiter.api.Test;
import org.ntrloc.graph.TestApplication;
import org.ntrloc.graph.TestDatabases;
import org.ntrloc.graph.benchmark.BenchmarkResults.Timing;
import org.ntrloc.graph.benchmark.ProjectionBenchmarkDataset.Seeded;
import org.ntrloc.graph.benchmark.ProjectionBenchmarkDataset.Size;
import org.ntrloc.graph.configuration.schema.binarytype.BinarySchemaService;
import org.ntrloc.graph.security.identity.user.PersonalAccessTokenService;
import org.ntrloc.graph.security.identity.user.UserStore;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import static org.assertj.core.api.Assertions.assertThat;
import static org.ntrloc.graph.benchmark.ProjectionBenchmarkDataset.ASSET;
import static org.ntrloc.graph.benchmark.ProjectionBenchmarkDataset.MEDIA;
import static org.ntrloc.graph.benchmark.ProjectionBenchmarkDataset.REGIONS;
import static org.ntrloc.graph.benchmark.ProjectionBenchmarkDataset.VIDEO;
import static org.ntrloc.graph.benchmark.ProjectionBenchmarkDataset.PRODUCT;
import static org.ntrloc.graph.benchmark.ProjectionBenchmarkDataset.SUPPLIERS;

/**
 * Live projection performance benchmark. Not a test: the name doesn't end in "Test", so ordinary
 * builds never run it. Run it on its own with the `benchmarks` profile:
 *
 * <pre>
 *   mvn -pl domain-graph-starter test -Dbenchmarks -DskipUiTests -Dfrontend.skip=true
 * </pre>
 *
 * It seeds a dataset through the HTTP APIs (ProjectionBenchmarkDataset), analyzes it, times each projection
 * scenario as an admin and as a non-admin who can see a quarter of the data, saves the results
 * (BenchmarkResults) and compares them with an earlier run. Options, as -D properties:
 *
 * <pre>
 *   benchmarks.products / .parts / .suppliers   dataset size (default 10000 / 5000 / 100)
 *   benchmarks.videos                           videos for the binary scenarios (default 10000; see binaryScenarios)
 *   benchmarks.warmup / .iterations             requests per scenario (default 10 / 40)
 *   benchmarks.label                            name this run, e.g. "baseline"
 *   benchmarks.compareTo                        "previous" (default), a label, or a file name
 *   benchmarks.threshold                        regression threshold on the median, % (default 15)
 *   benchmarks.failOnRegression                 fail the run on a regression (default false)
 *   benchmarks.dir                              results directory (the profile sets it)
 * </pre>
 */
@SpringBootTest(classes = TestApplication.class, webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class ProjectionBenchmark {

    @DynamicPropertySource
    static void registerDatabase(DynamicPropertyRegistry registry) {
        TestDatabases.registerFresh(registry, "projection_benchmark");
    }

    @LocalServerPort
    private int port;

    @Autowired
    private JsonMapper json;

    @Autowired
    private org.springframework.jdbc.core.simple.JdbcClient jdbc;

    @Autowired
    private UserStore userStore;

    @Autowired
    private PersonalAccessTokenService tokens;

    @Autowired
    private BinarySchemaService binarySchema;

    private record Scenario(String name, String path, Map<String, Object> body, ToLongFunction<JsonNode> resultCount) {}

    @Test
    void projectionPerformance() {
        var http = new BenchmarkHttp("http://localhost:" + port, json);
        String adminToken = tokens.issueForUser(
                userStore.findUserByEmail("root@example.com").orElseThrow().id(), "projection-benchmark", null).rawToken();

        Size size = new Size(intProperty("benchmarks.products", 10_000), intProperty("benchmarks.parts", 5_000),
                intProperty("benchmarks.suppliers", 100));
        System.out.printf("%nSeeding %d products, %d parts, %d suppliers...%n", size.products(), size.parts(), size.suppliers());
        var dataset = new ProjectionBenchmarkDataset(http, adminToken);
        Seeded seeded = dataset.seed(size);
        System.out.printf("Seeded in %.1f s%n", seeded.seedMillis() / 1000.0);
        // Fresh planner statistics, as autovacuum would have them in a running system: timing right after a bulk
        // load measures whatever plan stale statistics happen to produce (seen 2026-11-30: a 7x swing from a
        // change in the data's shape alone).
        jdbc.sql("ANALYZE").update();

        int warmup = intProperty("benchmarks.warmup", 10);
        int iterations = intProperty("benchmarks.iterations", 40);
        Map<String, String> principals = new LinkedHashMap<>();
        principals.put("admin", adminToken);
        principals.put("user", seeded.userToken());

        List<Timing> timings = new ArrayList<>();
        for (Scenario scenario : scenarios(seeded)) {
            for (var principal : principals.entrySet()) {
                timings.add(time(http, scenario, principal.getKey(), principal.getValue(), warmup, iterations));
            }
        }
        checkCounts(timings, seeded);
        List<String> notFlat = binaryScenarios(http, dataset, seeded, principals, warmup, iterations, timings);
        System.out.print(BenchmarkResults.table(timings));

        var results = new BenchmarkResults(Path.of(System.getProperty("benchmarks.dir", "../benchmark-results/projection")), json);
        Path saved = results.save(System.getProperty("benchmarks.label", ""), runInfo(seeded, warmup, iterations), timings);
        System.out.println("Saved " + saved.toAbsolutePath().normalize());

        double threshold = Double.parseDouble(System.getProperty("benchmarks.threshold", "15"));
        results.find(System.getProperty("benchmarks.compareTo", "previous"), saved).ifPresentOrElse(baseline -> {
            List<String> regressions = results.compare(baseline, timings, threshold);
            if (Boolean.parseBoolean(System.getProperty("benchmarks.failOnRegression", "false"))) {
                assertThat(regressions).as("projection regressions").isEmpty();
            }
        }, () -> System.out.println("No earlier run to compare with."));
        assertThat(notFlat).as("binary scenarios that didn't stay flat").isEmpty();
    }

    // The binary scenarios, timed twice: with 1% of the videos, then all of them. Binaries are seeded with SQL
    // (BinaryBenchmarkSeeder), the videos holding them through the HTTP API. Traversal should stay flat: each
    // scenario's median with every video within FLATNESS times its median with 1%. For a page of videos, what's held to
    // that is what binaries add (the page with them, less the page without): the page itself -- sorting every video by
    // name to find the first 50 -- is the item projection's, and grows with it, as a page of products does. Under a
    // millisecond counts as one, so noise in a tiny difference isn't read as growth. Returns the scenarios that didn't
    // stay flat; adds both timings to `timings`, the 1% ones named for their size.
    private List<String> binaryScenarios(BenchmarkHttp http, ProjectionBenchmarkDataset dataset, Seeded seeded,
                                         Map<String, String> principals, int warmup, int iterations, List<Timing> timings) {
        int videos = intProperty("benchmarks.videos", 10_000);
        int small = Math.max(REGIONS.size(), videos / 100);
        var seeder = new BinaryBenchmarkSeeder(jdbc, binarySchema.schema(), userStore.findUserByEmail("root@example.com").orElseThrow().id());
        dataset.createVideoSchema(seeded.readerGroupId());

        System.out.printf("%nSeeding %d videos with %d derivatives each...%n", small, BinaryBenchmarkSeeder.KEYFRAMES + 1 + BinaryBenchmarkSeeder.CONVERSIONS);
        List<UUID> firstVideos = seeder.videos(0, small);
        seeder.derivatives(firstVideos);
        UUID visibleVideo = dataset.createVideos(0, firstVideos).getFirst();
        jdbc.sql("ANALYZE").update();
        List<Timing> few = timeVideos(http, principals, warmup, iterations, visibleVideo, firstVideos.getFirst(), small);

        System.out.printf("Seeding %d more videos...%n", videos - small);
        for (int from = small; from < videos; from += VIDEO_BATCH) {
            List<UUID> more = seeder.videos(from, Math.min(from + VIDEO_BATCH, videos));
            seeder.derivatives(more);
            dataset.createVideos(from, more);
        }
        jdbc.sql("ANALYZE").update();
        List<Timing> all = timeVideos(http, principals, warmup, iterations, visibleVideo, firstVideos.getFirst(), videos);

        List<String> notFlat = new ArrayList<>();
        System.out.printf("%nBinary traversal, %d videos against %d (flat: within %.0fx)%n", videos, small, FLATNESS);
        for (String principal : principals.keySet()) {
            for (String scenario : List.of(KEYFRAMES, LINKED_ITEMS, ATTACHABLE)) {
                flat(scenario + " / " + principal, median(few, scenario, principal), median(all, scenario, principal), notFlat);
            }
            flat(BINARIES_ON_A_PAGE + " / " + principal,
                    median(few, PAGE_WITH_BINARIES, principal) - median(few, PAGE_WITHOUT_BINARIES, principal),
                    median(all, PAGE_WITH_BINARIES, principal) - median(all, PAGE_WITHOUT_BINARIES, principal), notFlat);
        }
        for (Timing before : few) {
            timings.add(new Timing(before.scenario() + " (" + small + " videos)", before.principal(), before.iterations(), before.resultCount(),
                    before.medianMs(), before.p90Ms(), before.meanMs(), before.minMs(), before.maxMs()));
        }
        timings.addAll(all);
        return notFlat;
    }

    private static final String PAGE_WITH_BINARIES = "videos: page with binaries";
    private static final String PAGE_WITHOUT_BINARIES = "videos: page without binaries";
    private static final String BINARIES_ON_A_PAGE = "videos: what binaries add to a page";
    private static final String KEYFRAMES = "video: keyframes";
    private static final String LINKED_ITEMS = "binary: linked items";
    private static final String ATTACHABLE = "binary: attachable";

    private static void flat(String key, double before, double now, List<String> notFlat) {
        double ratio = now / Math.max(before, 1.0);
        boolean grew = ratio > FLATNESS;
        System.out.printf("%-40s %10.2f %10.2f %8.2fx%s%n", key, before, now, ratio, grew ? "  NOT FLAT" : "");
        if (grew) notFlat.add("%s: %.2f -> %.2f ms (%.2fx)".formatted(key, before, now, ratio));
    }

    private static double median(List<Timing> timings, String scenario, String principal) {
        return timings.stream().filter(t -> t.scenario().equals(scenario) && t.principal().equals(principal)).findFirst().orElseThrow().medianMs();
    }

    private static final double FLATNESS = 2.0;
    private static final int VIDEO_BATCH = 2_000;

    /**
     * Each binary scenario as each principal, with the counts checked: the admin sees every video, the reader a
     * quarter.
     */
    private List<Timing> timeVideos(BenchmarkHttp http, Map<String, String> principals, int warmup, int iterations, UUID visibleVideo,
                                    UUID visibleBinary, int videos) {
        ToLongFunction<JsonNode> total = r -> r.get("totalCount").asLong();
        Map<String, Object> page = Map.of("itemTypeName", VIDEO, "sort", byProperty("name", "ASC"), "limit", 50);
        List<Scenario> scenarios = List.of(
                new Scenario(PAGE_WITH_BINARIES, "/api/projection/collection", page, total),
                new Scenario(PAGE_WITHOUT_BINARIES, "/api/projection/collection", with(page, "binaries", Map.of()), total),
                new Scenario(KEYFRAMES, "/api/projection/item", Map.of("itemTypeName", VIDEO, "itemId", visibleVideo,
                        "binaries", Map.of(MEDIA, Map.of("links", Map.of("keyframes",
                                Map.of("sortField", "offsetMs", "sortDirection", "ASC", "limit", BinaryBenchmarkSeeder.KEYFRAMES))))),
                        r -> r.path("binaries").path(MEDIA).path(0).path("links").path("keyframes").size()),
                new Scenario(LINKED_ITEMS, "/api/projection/binary/linked-items", Map.of("binaryId", visibleBinary), total),
                new Scenario(ATTACHABLE, "/api/projection/binary/attachable",
                        Map.of("itemTypeName", VIDEO, "binaryLink", MEDIA, "limit", 50), r -> r.get("binaries").size()));
        List<Timing> timed = new ArrayList<>();
        for (Scenario scenario : scenarios) {
            for (var principal : principals.entrySet()) {
                Timing t = time(http, scenario, principal.getKey(), principal.getValue(), warmup, iterations);
                boolean admin = principal.getKey().equals("admin");
                long seen = admin ? videos : (videos + REGIONS.size() - 1) / REGIONS.size();
                long expected = switch (scenario.name()) {
                    case KEYFRAMES -> BinaryBenchmarkSeeder.KEYFRAMES;
                    case LINKED_ITEMS -> 1;
                    case ATTACHABLE -> Math.min(50, seen);
                    default -> seen;
                };
                assertThat(t.resultCount()).as(t.key() + " with " + videos + " videos").isEqualTo(expected);
                timed.add(t);
            }
        }
        return timed;
    }

    private List<Scenario> scenarios(Seeded seeded) {
        ToLongFunction<JsonNode> total = r -> r.get("totalCount").asLong();
        Map<String, Object> page = Map.of("itemTypeName", PRODUCT, "sort", byProperty("name", "ASC"), "limit", 50);
        return List.of(
                new Scenario("products: first page", "/api/projection/collection", page, total),
                new Scenario("products: deep page", "/api/projection/collection",
                        with(page, "offset", (int) seeded.visibleProducts() / 2), total),
                new Scenario("products: filtered, sorted", "/api/projection/collection", Map.of(
                        "itemTypeName", PRODUCT, "sort", byProperty("price", "DESC"), "limit", 50,
                        "filter", Map.of("type", "AND", "predicates", List.of(
                                Map.of("type", "PROPERTY_VALUE", "propertyName", "quantity", "operator", "GREATER_THAN_OR_EQUAL", "value", "500"),
                                Map.of("type", "PROPERTY_VALUE", "propertyName", "price", "operator", "LESS_THAN", "value", "250")))), total),
                new Scenario("products: through a link", "/api/projection/collection", with(page, "filter",
                        Map.of("type", "LINK", "link", SUPPLIERS, "predicate", Map.of("type", "LINKED_ITEM", "predicate",
                                Map.of("type", "PROPERTY_VALUE", "propertyName", "region", "operator", "EQUALS", "value", "North")))), total),
                new Scenario("products: with links", "/api/projection/collection",
                        with(page, "links", Map.of(SUPPLIERS, Map.of())), total),
                new Scenario("products: with permissions", "/api/projection/collection",
                        with(page, "includePermissions", true), total),
                new Scenario("assets: cross-type", "/api/projection/collection",
                        Map.of("itemTypeName", ASSET, "sort", byProperty("name", "ASC"), "limit", 50), total),
                new Scenario("product: item with links", "/api/projection/item", Map.of(
                        "itemTypeName", PRODUCT, "itemId", seeded.visibleProductId(), "links", Map.of(SUPPLIERS, Map.of())),
                        r -> r.has("itemId") ? 1 : 0),
                new Scenario("products: by link count", "/api/projection/collection", Map.of("itemTypeName", PRODUCT, "limit", 50,
                        "aggregates", Map.of("supplierCount", Map.of("type", "LINK_COUNT", "link", SUPPLIERS)),
                        "sort", List.of(Map.of("type", "AGGREGATE", "aggregate", "supplierCount", "direction", "DESC"),
                                Map.of("type", "PROPERTY", "property", "name", "direction", "ASC"))), total));
    }

    private static List<Map<String, Object>> byProperty(String property, String direction) {
        return List.of(Map.of("type", "PROPERTY", "property", property, "direction", direction));
    }

    private static Map<String, Object> with(Map<String, Object> base, String key, Object value) {
        Map<String, Object> copy = new LinkedHashMap<>(base);
        copy.put(key, value);
        return copy;
    }

    private static Timing time(BenchmarkHttp http, Scenario scenario, String principal, String token, int warmup, int iterations) {
        long resultCount = -1;
        for (int i = 0; i < warmup; i++) {
            http.send(token, "POST", scenario.path(), scenario.body());
        }
        long[] nanos = new long[iterations];
        for (int i = 0; i < iterations; i++) {
            long started = System.nanoTime();
            String body = http.send(token, "POST", scenario.path(), scenario.body());
            nanos[i] = System.nanoTime() - started;
            long count = scenario.resultCount().applyAsLong(http.parse(body));
            if (resultCount >= 0 && count != resultCount) {
                throw new IllegalStateException(scenario.name() + " returned " + count + " results, then " + resultCount);
            }
            resultCount = count;
        }
        return Timing.of(scenario.name(), principal, resultCount, nanos);
    }

    /** A fast answer only counts if it's the right one: the counts prove permission filtering held. */
    private static void checkCounts(List<Timing> timings, Seeded seeded) {
        for (Timing t : timings) {
            boolean admin = t.principal().equals("admin");
            long expected = switch (t.scenario()) {
                case "products: filtered, sorted", "products: through a link" -> -1;
                case "assets: cross-type" -> admin ? seeded.size().products() + seeded.size().parts() : seeded.visibleAssets();
                case "product: item with links" -> 1;
                default -> admin ? seeded.size().products() : seeded.visibleProducts();
            };
            if (expected >= 0) {
                assertThat(t.resultCount()).as(t.key()).isEqualTo(expected);
            } else {
                assertThat(t.resultCount()).as(t.key()).isPositive();
            }
        }
    }

    private static Map<String, Object> runInfo(Seeded seeded, int warmup, int iterations) {
        Map<String, Object> run = new LinkedHashMap<>();
        run.put("startedAt", OffsetDateTime.now().toString());
        run.put("commit", git("rev-parse", "--short", "HEAD"));
        run.put("uncommittedChanges", !git("status", "--porcelain").isBlank());
        run.put("java", Runtime.version().toString());
        run.put("os", System.getProperty("os.name") + " " + System.getProperty("os.arch"));
        run.put("processors", Runtime.getRuntime().availableProcessors());
        run.put("dataset", seeded.size());
        run.put("seedSeconds", seeded.seedMillis() / 1000.0);
        run.put("warmup", warmup);
        run.put("iterations", iterations);
        return run;
    }

    private static String git(String... args) {
        try {
            var command = new ArrayList<String>();
            command.add("git");
            command.addAll(List.of(args));
            Process process = new ProcessBuilder(command).redirectErrorStream(true).start();
            String out = new String(process.getInputStream().readAllBytes(), StandardCharsets.UTF_8).trim();
            return process.waitFor() == 0 ? out : "unknown";
        } catch (IOException e) {
            return "unknown";
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return "unknown";
        }
    }

    private static int intProperty(String name, int defaultValue) {
        return Integer.parseInt(System.getProperty(name, String.valueOf(defaultValue)));
    }
}

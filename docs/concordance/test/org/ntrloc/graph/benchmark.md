# org.ntrloc.graph.benchmark (tests)

Comments moved out of this package's code: the originals of what was cut or reworded there, and pointers into the
design documents. See [the concordance README](../../../../README.md).

## BenchmarkResults

### `BenchmarkResults`

One benchmark run's results: saved as JSON under the results directory (outside target/, so
`mvn clean` keeps them), and compared against an earlier run.

Timings depend on the machine, so compare runs from the same one. A run's median is what's
compared; one slower than the threshold counts as a regression.

## BinaryBenchmarkSeeder

### `BinaryBenchmarkSeeder`

References: docs/ntrloc-binary-space-plan.md §7

## FanOutWriteBenchmark

### `FanOutWriteBenchmark`

Writes that fan out across links (docs/ntrloc-pipeline-links-plan.md step 5), run with ProjectionBenchmark under
the `benchmarks` profile. A Cover's pipeline reads its Product's `embargoed`; for each N, a Product with N Covers,
and three writes to it, through HTTP as an admin:

  embargo toggle   flips `embargoed`: every Cover is decided again, in the same transaction
  title edit       read by no pipeline: what the preview costs with nothing reached
  validate toggle  /api/mutation/validate for the flip: the preview alone, nothing written

Options, as -D properties: benchmarks.fanOut.sizes (default 1,10,100,1000), benchmarks.fanOut.warmup /
.iterations (default 3 / 15), and benchmarks.label / .compareTo / .threshold as ProjectionBenchmark. Results go
to fan-out/ beside the projection results.

## ProjectionBenchmark

### `ProjectionBenchmark`

Live projection performance benchmark. Not a test: the name doesn't end in "Test", so ordinary
builds never run it. Run it on its own with the `benchmarks` profile:

  mvn -pl domain-graph-starter test -Dbenchmarks -DskipUiTests -Dfrontend.skip=true

It seeds a dataset through the HTTP APIs (ProjectionBenchmarkDataset), analyzes it, times each projection
scenario as an admin and as a non-admin who can see a quarter of the data, saves the results
(BenchmarkResults) and compares them with an earlier run. Options, as -D properties:

  benchmarks.products / .parts / .suppliers   dataset size (default 10000 / 5000 / 100)
  benchmarks.videos                           videos for the binary scenarios (default 10000; see binaryScenarios)
  benchmarks.warmup / .iterations             requests per scenario (default 10 / 40)
  benchmarks.label                            name this run, e.g. "baseline"
  benchmarks.compareTo                        "previous" (default), a label, or a file name
  benchmarks.threshold                        regression threshold on the median, % (default 15)
  benchmarks.failOnRegression                 fail the run on a regression (default false)
  benchmarks.dir                              results directory (the profile sets it)

### `ProjectionBenchmark#binaryScenarios(BenchmarkHttp, ProjectionBenchmarkDataset, Seeded, Map, int, int, List)`

References: docs/ntrloc-binary-space-plan.md §7

## ProjectionBenchmarkDataset

### `ProjectionBenchmarkDataset`

Seeds the benchmark's dataset entirely through ntrloc's HTTP APIs, as an admin:

- BenchAsset, with subtypes BenchProduct and BenchPart (for cross-type projection), and
  BenchSupplier, linked to products (products see "suppliers", suppliers see "products");
- four region categories, applied by each concrete type's category decision pipeline from the item's
  region, so every item carries exactly one;
- a non-admin in a "bench-readers" group that may read items marked North (and their properties
  and links), so a quarter of the data is visible to them -- the permission-filtered path.

Values come from a fixed seed, so every run builds the same data.

### `ProjectionBenchmarkDataset#createRegionCategories(UUID, String)`

References: docs/ntrloc-changesets-plan.md Phase 3

### `ProjectionBenchmarkDataset#createReader(JsonNode, UUID, UUID)`

References: docs/ntrloc-roles-plan.md A.4

### `ProjectionBenchmarkDataset#createReader(JsonNode, UUID, UUID)`

References: docs/ntrloc-changesets-plan.md Phase 4

### `ProjectionBenchmarkDataset#viewerRole(JsonNode, String, UUID, List, UUID, List, String)`

References: docs/ntrloc-changesets-plan.md step 1.3

### `ProjectionBenchmarkDataset#createVideoSchema(String)`

References: docs/ntrloc-binary-space-plan.md §7

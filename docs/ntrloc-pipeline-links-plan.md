# ntrloc Category Pipelines Across Links — Plan

Status: agreed 2026-12-07. Comes before any more work on contracts (schema evolution Phase 6), which waits on it.

## Why

A category pipeline runs only when the item it categorizes is itself created or updated, and it reads linked items
from the committed register. So for the canonical case, **covers for embargoed products** (a Cover pipeline reading
its Product's `embargoed` and `owner`):

- embargoing a Product leaves its Cover's categories (and so its read markers) as they were;
- linking a Cover to an embargoed Product, or unlinking it, does too;
- a Cover created with its Product and their link in one request is judged without that Product.

The Cover catches up only when edited itself or recalculated. `CountedPredicateCategoryDecisionIntegrationTest`
records the first as intended ("the Photographer's pipeline is never re-evaluated by this alone").

## Decided (user, 2026-12-07)

1. **Same transaction.** A change that moves another item's categories moves them in the same transaction, for now
   with no limit on how many items that reaches.
2. **Decide in `prepare()` against a preview** (the design agreed 2026-10-07, never built): stage, then in a savepoint
   run the register part of `commit()`'s flip, evaluate with ordinary reads, roll back to the savepoint, and record
   the decisions as ledger entries. Nothing outside the register runs in the preview.
3. **A reached item's change is an item change like any other** (2026-10-08): folded into its entry in the
   transaction, or a new entry for it.
4. **Product/Cover first, from the UI down to the database:** the example is built in the running admin UI (types,
   categories, the pipeline in the editor) and each step is checked there as well as in tests.
5. **Cover → Product is 1–1** in the example; quantifying over to-many steps is later work.

## Steps

| Step | What | Checkpoint |
|---|---|---|
| 0 | **The example in the running UI:** Product (`embargoed`, `owner`), Cover with its 1–1 link, the categories, and the pipeline from the user's sketch built in the pipeline editor. Record what happens today, and what the editor can't express. | Notes in Progress; anything the editor lacks becomes a step |
| 1 | **Preview in `prepare()`:** stage before evaluating; a nested transaction (savepoint) runs the register flip, the pipelines decide, and it rolls back. | Integration: Cover, Product and link in one request, Cover categorized from the new Product; an aborted transaction leaves nothing; no conformance, in-use, binary or cardinality effects from the preview |
| 2 | **Reaching back:** each pipeline's read paths (Cover → `product` → `embargoed`), followed backwards from a changed fact, or from a link made or removed on a path. | Unit: paths, two hops, symmetric links |
| 3 | **Re-categorizing reached items** in the same preview and transaction. | Integration: embargo and un-embargo a Product, link and unlink, the two-hop Photographer test re-evaluated; UI |
| 4 | **Validation agrees:** `/api/mutation/validate` previews the same way, in a transaction always rolled back. | Integration: validate and the write decide the same categories |
| 5 | **Measuring:** projection benchmark, plus the time to edit a Product with N linked Covers. | Numbers in Progress |

Later: steps across to-many perspectives say any, all or each (and raising a maximum from 1 is flagged while a
pipeline reads it as one); pipelines read link properties (`StepToLink`); then contracts again.

## Progress

- **2026-12-07:** plan agreed.
- **2026-12-07, step 0 (in progress):** in the running admin UI: controlled list Owner (Clubs, Education, Trade);
  Product (`title`, `embargoed` boolean, `owner` from Owner); Cover (`title`) with link `product` (1) / `cover`
  (0–1); changeset "Covers for embargoed products" with the seven categories of the user's sketch. In the pipeline
  editor so far: conditions `product.embargoed is true`, `product.owner = Clubs`, `product.owner = Education`
  (saved in the changeset). The editor reaches across the link ("Linked item: product (Product)"), offers the
  list's values, and phrases the reads in the singular, as the sketch does. The sketch's true/false switch maps
  onto two Filters: gate `embargoed is true`, and gate NONE of it. Building by synthetic pointer events is slow:
  new blocks land where dropped and overlap, wiring is pin-to-pin dragging.
- **2026-12-07, step 0 done:** the user finished the pipeline in the editor and applied the changeset: two
  single-output Selects by `product.owner`, one conditional on `product.embargoed is true`, the other on `is false`.
  Today's behaviour, through the mutation API: a Cover created with its link to an already existing embargoed
  Product gets **no** categories, nor does one created with its Product and link in one request. Both get the right
  one ("Clubs embargoed cover", "Trade embargoed cover") from a recalculation afterwards. Since a Cover must have
  its Product (minimum 1), its link always comes in the request that creates it, and the pipeline reads links (and
  the Product) from the committed register, so a Cover is never categorized when it's made. Step 1 fixes that.
- **2026-12-07, steps 2-3 done:** `ReadPaths` (access): a pipeline's read paths, the perspectives stepped through and
  what's read at the end (property, state machine, or null for the linked items themselves), resolved as
  `SignalEvaluator` resolves subjects (a counting condition's own-subject sub-tests start from each counted item).
  `PipelineReach` (coordinator): the pipelines of any type watching what the transaction changed
  (`PipelineSource.pipelinesWatchingAny`, on the existing watch index), then back from each changed fact of an
  existing item, and each end of a link made or removed, through each step's far perspective, in the preview.
  `PipelineCategoryDecisionService` re-decides each item reached with all its type's pipelines (as `recalculation`
  does) and folds it into the item's entry in the transaction or adds one; items created or deleted in the
  transaction are skipped; a removed link's ends are read before the preview deletes it. Tests: `ReadPathsTest` (5);
  `CoverCategoryAcrossLinkIntegrationTest` + embargo, lifting it, moving a Cover to an embargoed Product and back
  (with the Cover's entry in the same ledger transaction); the two-hop Photographer test now asserts the publish
  re-categorizes the Photographer, and back to draft removes it. Build green, 1,835. Benchmark `links-step-3b` vs
  step-3.4c: all within +11.7% (a first run right after the build flagged first page / admin at +18.1%; the read
  path is untouched). Live: embargoing Cover D's Clubs Product moved the Cover from "Clubs cover edit" to "Clubs
  embargoed cover"; changing the Product's owner to Trade moved it to "Trade embargoed cover". Next: step 4.
- **2026-12-08, step 4 done:** `LedgerRegisterCoordinator.previewCategories(entries, actor, createdDate)`: no-op filter
  and cascade as `prepare()`, stage under a throwaway transaction id, the same flip-and-decide, all in a savepoint
  rolled back; it joins the caller's transaction. `MutationRequestProcessor.assemble` (shared by validate and
  process) decides through it over all the request's entries, links included, where it used to enrich only item
  entries against the committed register. So a new Cover's categories, and those of items reached through links,
  are what the write will give them, and an item reached that leaves the user's sight is warned about like an
  edited one. `validate` is no longer `readOnly` (it stages, then rolls back). `process()` now stages twice (the
  preview here, then `prepare()`'s own); step 5 measures it. The one-argument `enrichWithPipelineDecisions` is
  gone. Tests (`CoverCategoryAcrossLinkIntegrationTest` + 3): a non-admin who sees only embargoed Covers isn't
  warned about a new Cover with an embargoed Product, and the write puts it there; is warned when the Product isn't
  embargoed; the coordinator's preview of an embargo reaches the Cover, leaves the register as it was, and the
  write agrees. Build green, 1,838. Benchmark `links-step-4` vs step-3.4c: all within +3.6%. Live: `/validate`
  for a new Cover with a new embargoed Product returns ready (200).
- **2026-12-08, step 5 done:** `FanOutWriteBenchmark` (runs with the `benchmarks` profile, beside
  `ProjectionBenchmark`; alone with `-Dtest=FanOutWriteBenchmark`; results in `benchmark-results/fan-out`): a Product
  with N Covers whose pipeline reads `product.embargoed`, three writes over HTTP as admin, and a check that every Cover
  follows its Product. Run `links-step-5`, median ms (3 warmup, 15 timed):

  | N | embargo toggle | title edit | validate toggle |
  |---|---|---|---|
  | 1 | 19.5 | 14.9 | 8.5 |
  | 10 | 42.4 | 12.2 | 18.1 |
  | 100 | 270 | 13.5 | 143 |
  | 1000 | 3,739 | 23.9 | 2,066 |

  Linear in N: about 2 ms per reached Cover to decide (validate), 3.7 ms per Cover to write (decided twice, in
  `assemble` and in `prepare()`, then applied). An edit no pipeline reads stays flat. Per reached item,
  `recalculation` reads its type, its merged properties, its pipeline attribution replayed from the ledger (which
  grows with the item's history: each toggle adds a Cover entry), and the evaluator reads across the link, all one
  item at a time. Candidates, not yet decided: decide once per write (pass `assemble`'s decisions on, or skip its
  preview when nothing it decides is used), batch the reads for reached items, keep pipeline attribution in the
  register rather than replaying the ledger, and a limit or deferral beyond some N.
- **2026-12-08, fan-out made cheaper (user chose "decide once" as B, and batching):**
  - **B:** `assemble` previews only what its caller reads. Validate: everything, reached items included. A write:
    new items' categories, for a non-admin's role checks, and nothing for an admin; `prepare()` decides the rest.
    `previewCategories(..., includeReached)`; `enrichWithPipelineDecisions` with null link ends decides only the
    entries' own items.
  - **Batching:** `recalculations(items)` decides all reached items together, and `recalculation(item)` is that
    for one. Item types, properties (`currentPropertiesById(type, items)`) and ledger streams
    (`readItemStreams`) are each one query; pipelines are fetched once per type; `PrefetchedFacts` (a
    `FactResolver`) fetches along each pipeline's read paths a step at a time for all the items, reads anything
    else singly, and keeps it.
  - A profile of the 1,000-Cover write before batching: per Cover, about 0.13-0.16 ms per query for type,
    pipelines, properties and ledger replay, and 0.72 ms evaluating (link, the Product's type, its properties).
  - Fan-out, median ms (`links-step-5` -> B `links-step-5-b` -> batched `links-step-5-batched`):

    | N | embargo toggle | validate toggle |
    |---|---|---|
    | 10 | 42.4 -> 25.5 -> 16.0 | 18.1 -> 19.2 -> 11.4 |
    | 100 | 270 -> 146 -> 50 | 143 -> 140 -> 44 |
    | 1000 | 3,739 -> 1,738 -> 567 | 2,066 -> 2,114 -> 693 |

  - Build green, 1,838. Projection benchmark `links-step-5-batched` vs step-3.4c: all within +13.1%. Still open:
    pipeline attribution kept in the register (the ledger replay is now one query, but its size grows with
    each item's history), and a limit or deferral for very large fan-outs.
- **2026-12-07, step 1 done:** `prepare()` stages first, then decides categories in a nested transaction
  (savepoint): the register part of `commit()`'s flip (commit items and links, delete links and items), the
  pipelines with ordinary reads, rollback; then conformance and the ledger append as before. Also needed, found on
  the way: a create now runs **every** pipeline of its type (`pipelinesFor`), not only those watching the facts it
  sets -- the Cover pipeline watches only `product` and the Product's properties, so a new Cover's pipeline was
  never even fetched. And a pre-existing bug: aborting a prepared transaction that created an item and a link to it
  failed (500), since staged items were deleted before the staged links whose perspective rows refer to them;
  `RegisterStore.abort` now deletes links first. `CoverCategoryAcrossLinkIntegrationTest` (4, with
  `CoverTestDomainInitializer`). Build green, 1,827. Benchmark vs step-3.4c: a first run flagged three scenarios
  (+16 to +22%), a rerun (`links-step-1b`) none, all within +13.2%; the read path is untouched, though most
  scenarios ran 4-9% above earlier runs (machine load, Vite and Chrome running). Live: a Cover made for an existing
  embargoed Education Product got "Ed. embargoed cover"; one made with a non-embargoed Clubs Product in one request
  got "Clubs cover edit".
- **2026-12-07, conditional Select (user asked):** a Select's `gate` is now its block-wide "if", as on Add, Remove and
  Set: while it doesn't hold, the Select isn't evaluated, no row adds anything, and items pass on through
  (Otherwise). Otherwise has no gate of its own any more: it passes items on exactly when no row matched (it was an
  authored NONE gate over the rows' conditions, which the user pointed out is unrelated to the block's "if"). Editor:
  a Conditional switch on the Select inspector; switched on, the input strip splits into input over "if", as on Add.
  Guided assembly folds the Select's "if" into each row's path when both are ALL. No stored pipeline had a Select,
  so none needed converting. New `PipelineEvaluatorTest` case; pipeline tests green (63). Fix found by the user: a
  condition group connected to a Select's "if" vanished, because a group read only by one Select was drawn inside
  it as its tests; now only the Select's rows make a group its tests.
- **2026-12-07, Select "Separate outputs" (user asked):** on by default (as before: one output per test plus
  Otherwise). Off: one output for the whole block, carrying every matched test's categories, and items unchanged
  when none matched or the Select wasn't evaluated; its tests can't be routed from (validation and evaluator), and
  the editor drops their connections when it's switched off and draws no (Otherwise) row. JSON `separateOutputs`,
  absent meaning true. Tests: `PipelineEvaluatorTest`, `PipelineTest`.
- **2026-12-08, missing values and otherwise pins (user's decisions):** after the user's Cover pipeline showed a gap
  (`embargoed` is optional; its tests covered true and false, not unset), the user chose, for now and instead of
  completeness checks: (1) a missing value is not false. Every value test fails on one, "not" tests included (≠ on
  text, numbers, dates; "is false"); only the presence tests see it. A missing list is an empty list ("is empty"
  and "excludes" pass, size 0). (2) An optional **Otherwise** switch on a condition, condition group, or counting
  condition: off by default; on, the block gains an otherwise pin, holding when none of its conditions does (a
  single condition's: when it doesn't). Model: nullable `otherwiseId` on `Condition` and `ConditionGroup`;
  `SignalEvaluator` and `Pipeline`'s pin set know it; guided assembly treats it as a NONE gate (no path). Editor:
  the switch in the inspector, an "(Otherwise)" row with its pin at the block's bottom, dropped from gates when
  switched off; refIds `new-otherwise-N`. Not for a group that is a Select's tests (the Select has its own).
  Tests: `PredicateEvaluatorTest` (missing passes no value test; false is a value; a missing list is empty),
  `PipelineEvaluatorTest` (a condition's and a group's otherwise, the true/false/unset switch), `PipelineTest`,
  `ChangesetPipelinesIntegrationTest` (an otherwise refId saved). Checked in the editor (in a discarded changeset).
  Existing items keep their categories until changed or recalculated. Next, agreed: counting conditions in the
  editor, link properties; completeness checks later, if at all.
- **2026-12-08, counting conditions in the editor:** `CountedPredicate` gains an optional `counts` (PASSING, the
  default; or FAILING), so "all of them" is `count = 0` over FAILING; the rest compare how many pass (any > 0, none
  = 0, at least / at most / exactly n). Evaluator fix found on the way: a group of tests (all/any/none) with no
  subject of its own, as a counting condition's test, was evaluated against the item rather than the counted value;
  now each of its tests is, as a single test is (`SignalEvaluator.evaluateAtInstance`, and `ReadPaths` alike).
  Editor: the counting condition's inspector has "How many" (any / all / none of them, at least / at most / exactly
  n) and its test of each item -- the same test editor, its Reads starting from the counted item's type (a test's
  subject within a count is relative to each counted item, as the evaluator reads it; the editor turns it into one
  from the pipeline's item only to offer tests and check problems: `countedScope`, `within`). The diagram names what
  a nested test reads ("property: lastName"). Tests: `SignalEvaluatorTest` (all of them, with a photo lacking the
  value; a group per counted value), `ReadPathsTest` (a counting condition's group). Checked in the editor (Product:
  contributors, lastName = Smith, at least 2 / all of them; saved in a changeset since discarded, stored as
  expected). Next: link properties.
- **2026-12-08, link properties:** a pipeline reads a link's own properties. `StepToLink` (already in the model)
  now evaluates: it stands on an item's links on a perspective (one, or each in a count), from which a
  `StepToProperty` reads the link's property and a `StepToItem` goes through that link to its far item.
  `FactResolver` gains `linksOf` (each link with its far item) and `propertiesOfLink` (`RegisterStore`, cached in
  `PrefetchedFacts`); evaluation resolves through a `ContextResolver.Scope` -- an item, or a link a count over links
  stands on -- so a per-link test can read the link's property and its far item's together (correlated).
  `ReadPath.onLink` marks a path ending on a link's property; `PipelineReach` re-decides, in the same transaction,
  the items standing on the near end of a link whose property a `LinkUpdateEntry` changes (and back from them).
  Editor: on an item, "Link: x (its properties)" / "Links, for each: x (their properties)" (links that have
  properties); on a link, the link itself, "Link property: …", or "Its <far item>"; a count over links tests each
  link with Reads starting there. Subjects say "link property: product.approved", "link: contributors". Tests:
  `ContextResolverTest` (a link step, its property, its far item; replaces "not yet supported"),
  `SignalEvaluatorTest` (a link's property; counting links correlated with their far items), `ReadPathsTest` (2),
  `CoverLinkPropertyIntegrationTest` (fixture link property `approved`: a Cover made with an approved link; none;
  approving and withdrawing re-categorizes the Cover, in the approving transaction). Checked in the editor
  (Product: each contributors link, role = Author and its Contributor's lastName = Smith; saved in a changeset since
  discarded, stored as expected). Not yet: link properties in batched prefetch (read per link), and guided assembly
  offers no paths through them (as for any linked read).

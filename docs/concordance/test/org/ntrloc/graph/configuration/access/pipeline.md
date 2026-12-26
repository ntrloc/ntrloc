# org.ntrloc.graph.configuration.access.pipeline (tests)

Comments moved out of this package's code: the originals of what was cut or reworded there, and pointers into the
design documents. See [the concordance README](../../../../../../README.md).

## CategoryDecisionPipelineStoreIntegrationTest

### `CategoryDecisionPipelineStoreIntegrationTest`

Proves the JSONB round trip itself -- a pipeline exercising every structural shape the model
offers (a TotalityPredicate over two value predicates, AddCategories/RemoveCategories/Filter, multi-step
routing) has to come back bit-for-bit equal, not just "close enough", since prepare()'s evaluation
depends on exact ids surviving the trip (a gate/signal UUID that silently changed would resolve to
nothing and throw).

## ChangesetPipelinesIntegrationTest

### `ChangesetPipelinesIntegrationTest`

References: docs/ntrloc-changesets-plan.md Phase 3

## CountedPredicateCategoryDecisionIntegrationTest

### `CountedPredicateCategoryDecisionIntegrationTest`

Proves the exact live bug this round of work fixed, end to end through the real coordinator and a
real register (not a fake FactResolver): a CountedPredicate whose subject steps through two levels
of to-many links (self -> photos (each) -> portfolios (each) -> state machine) used to throw
UnsupportedOperationException the moment PipelineCategoryDecisionService ever evaluated it --
SignalEvaluatorTest already covers the pure evaluation logic with an in-memory FactResolver; this
covers RegisterStore's own FactResolver implementation (linkedItemIds/currentStateId)
against real register_item_item_link_perspective/register_item_item_link rows.

### `CountedPredicateCategoryDecisionIntegrationTest#publishedPortfolioPipeline(UUID)`

self -> photos (each) -> portfolios (each) -> state machine, subPredicate STATE_EQUALS with no
subject of its own (inherits each (photo,portfolio) pair's own resolved state directly),
countPredicate "count > 0" -- the exact shape the live Photographer pipeline was authored with.
The AddCategories block is gated on this condition alone; a second, unrelated condition
("active") exists purely so the pipeline is ever fetched at all -- see WatchDerivation's own
comment: a change to a link perspective id (what the counted condition's own subject
references) is never itself a "changed fact" on the item it's declared against, since a link
perspective id can never appear in an ItemUpdateEntry's own properties/stateChanges keys. The
real pipeline this reproduces was, identically, only ever re-evaluated because it *also*
watched an ordinary property (genres) on the same item.

### `CountedPredicateCategoryDecisionIntegrationTest#countedPredicate_overTwoLevelsOfLinkedItems_reflectsTheLinkedPortfoliosCurrentState()`

References: docs/ntrloc-pipeline-links-plan.md step 3

## CountedPredicateTestDomainInitializer

### `CountedPredicateTestDomainInitializer`

Dedicated fixture for CountedPredicateCategoryDecisionIntegrationTest -- mirrors the real,
production Photographer category-decision pipeline's own shape (self -> photos (each) -> portfolios
(each) -> state machine) at a scale small enough to drive deliberately from a test: Photographer
-> (photos) -> Photo -> (portfolios) -> Portfolio, with Portfolio carrying the one state machine
the CountedPredicate reads. Kept separate from CoordinatorTestDomainInitializer (no link/state
machine chain of its own) rather than extending it, same reasoning every other dedicated fixture in
this test tree already uses.

## CoverCategoryAcrossLinkIntegrationTest

### `CoverCategoryAcrossLinkIntegrationTest`

Covers categorized from their Product (docs/ntrloc-pipeline-links-plan.md): the pipeline decides against the
register as the transaction will leave it (step 1), so a Cover made with its link -- and with its Product, in one
request -- is categorized when it's made; and a change to its Product, or to which Product it has, categorizes it
again in the same transaction (steps 2-3). Validation decides as the write does (step 4).

### `CoverCategoryAcrossLinkIntegrationTest#embargoedCoverViewer()`

--- Validation decides as the write does (step 4) ---

## CoverTestDomainInitializer

### `CoverTestDomainInitializer`

References: docs/ntrloc-pipeline-links-plan.md

## PipelineCategoryDecisionIntegrationTest

### `PipelineCategoryDecisionIntegrationTest`

Proves the first evaluator slice (a property change on the item itself driving its own categories)
is actually wired into LedgerRegisterCoordinatorImpl.prepare(), not just exercised in isolation
by PipelineEvaluatorTest -- now reading through CategoryDecisionPipelineStore, the real (only)
PipelineSource. Every test creates its own throwaway pipeline and deletes it in a finally block,
same discipline CategoryAndGrantStoreIntegrationTest's rule tests used, since this suite's
Postgres container and Spring context are shared across the whole run.

### `PipelineCategoryDecisionIntegrationTest#aManuallyAppliedCategory_survivesAPipelineReEvaluationThatWouldOtherwiseDropIt()`
At `UUID unrelatedTxn = UUID.randomUUID();`

This update DOES touch color -- it's a change the pipeline watches, so it genuinely
re-evaluates (color is still "blue", still doesn't match "red"). The category still
doesn't survive because the pipeline wants it: replayCurrentPipelineAttribution sees
a ManuallyAppliedCategory, not a PipelineAppliedCategory, so there's nothing for this
pipeline to remove regardless of what it decides.

### `PipelineCategoryDecisionIntegrationTest#tripwirePipeline(UUID)`

A "tripwire" pipeline: its gate's Context is a StepToLink, which ContextResolver doesn't
support yet and throws UnsupportedOperationException for -- so if PipelineCategoryDecisionService
ever actually evaluates this pipeline, prepare() throws. WatchDerivation records its watched
fact as the link perspective id (not any property), so it's a decisive way to prove "this
pipeline was never even invoked" from outside: no exception means it was correctly skipped,
not just that it happened to decide nothing.

### `PipelineCategoryDecisionIntegrationTest#aPipelineWatchingTheChangedPropertyRuns_whileAPipelineOnAnotherItemTypeIsNeverEvaluated()`

Bound to a *different* item type than the color pipeline below -- an item type has at most one
pipeline (see CategoryDecisionPipelineStore's own comment), so two pipelines can no longer
coexist on the same type the way this test originally proved fact-level discrimination. Type
scoping is a hard SQL filter either way (pipelinesWatching's own WHERE item_type_id = ...), so
this still decisively proves a mutation to one item type never reaches another type's pipeline
-- it just does it across types now instead of within one.

## PipelineEvaluatorTest

### `PipelineEvaluatorTest`

First evaluator slice: an item's categories driven by a property change on the item itself -- the
same scenario the retired RuleAppliedCategory mechanism covered, now via the pipeline's own
Context/Predicate/carrier model instead of a DMN decision. Each test builds its own throwaway
Pipeline; selfId is a plain random UUID throughout since none of these scenarios touch
IdentityPredicate.

### `PipelineEvaluatorTest#select_rowsEachFeedTheirOwnFilterGatedByASharedCondition_evaluatedOnceReusedTwice()`
At `UUID genrePropertyId = UUID.randomUUID();`

Mirrors the actual Photographer pipeline shape: <select> on genres routes whichever category
matched through its own <filter>, both filters sharing one condition, pulled once and reused
-- see SignalEvaluator's own "a condition runs at most once per evaluation" comment. The
shared condition here is a plain property check, standing in for "has an approved portfolio
photo" (that one needs CountedPredicate, not yet evaluatable -- see SignalEvaluator's own
UnsupportedOperationException) -- this isolates the wiring/fan-out-reuse behavior instead.

## WatchDerivationTest

### `WatchDerivationTest#aPipelineWithNoSignalsWatchesOnlyItemCreated()`

A pipeline with no signals at all (e.g. a bare <set> with no gate) can never be triggered by
a fact change, since it references no fact -- but it still needs exactly one trigger to ever
run. ITEM_CREATED is that trigger; see WatchDerivation's own comment on the sentinel. This is
deliberately distinct from selfSubjectWithNoStepsWatchesNothing above: that pipeline DOES have
a real, admin-authored gate (a bare Self subject that just doesn't resolve to a watchable id),
and must stay watching nothing rather than being mistaken for unconditional.

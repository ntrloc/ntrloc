# org.ntrloc.graph.configuration.access.pipeline

Comments moved out of this package's code: the originals of what was cut or reworded there, and pointers into the
design documents. See [the concordance README](../../../../../README.md).

## CategoryDecisionPipelineAdminController

### `CategoryDecisionPipelineAdminController`

References: docs/ntrloc-changesets-plan.md Phase 3

## CategoryDecisionPipelineStore

### `CategoryDecisionPipelineStore`

Persists category decision pipelines, bound one-to-one with the item type they evaluate against --
enforced at the database level by a unique index on item_type_id (see the baseline migration), not
just a convention: an item type has at most one pipeline, never several, and a pipeline has no name
of its own -- it's identified by the item type it belongs to, the same way a state machine or a
trait is. The pipeline graph itself round-trips through JSONB via org.ntrloc.graph.access's own
sealed-interface Jackson annotations -- this repository never inspects its structure, only stores
and retrieves it. The real (only, for now) PipelineSource: LedgerRegisterCoordinatorImpl's
prepare()-time evaluation reads through pipelineWatching below; everything else here is the
admin-authoring surface (raw JSON for now -- no visual editor yet).

layout is the pipeline's own diagram (see PipelineLayout's own comment) -- stored alongside the
pipeline it describes, in the same row and the same create/update call, but never read by
pipelineWatching: evaluation only ever needs the pipeline itself, never how it's drawn.

Owns the watch-set invariant: createPipeline/updatePipeline always (re)derive and persist a
pipeline's watches (see WatchDerivation) in the same call that writes its graph, so there's no
path through this repository that can leave them out of sync -- callers never compute or pass
watches themselves.

### `CategoryDecisionPipelineStore#getAllPipelines()`

References: docs/ntrloc-schema-evolution-plan.md

## CategoryPathFinder

### `CategoryPathFinder`

References: docs/ntrloc-conformance-discussion-notes.md §35, §50

## ChangesetPipelineAdminController

### `ChangesetPipelineAdminController`

References: docs/ntrloc-changesets-plan.md Phase 3, §51

## ChangesetPipelineService

### `ChangesetPipelineService`

References: docs/ntrloc-changesets-plan.md Phase 3, §51

### `ChangesetPipelineService#copyInto(UUID, UUID, ChangesetIdMap)`

References: docs/ntrloc-changesets-plan.md step 5.8

## ChangesetPipelines

### `ChangesetPipelines`

References: docs/ntrloc-changesets-plan.md Phase 3

## DefaultPipelineInitializer

### `DefaultPipelineInitializer`

Every item type gets a category decision pipeline the moment it exists, rather than no pipeline at all, so
"what decides this type's access categories" always has an answer an admin can open and build on, instead of a
missing-pipeline special case every reader would otherwise need to handle. A concrete type's pipeline adds its
"Default <type>" category (2026-12-27): access is default-deny, so without one a new type's items would be in no
category, and admins would build the same category and pipeline for every type. Grants on it stay manual; existing
types were not backfilled; a rename of the type leaves the category's name alone. Mirrors DefaultUserGroupInitializer's own
onItemTypeCreated -- same event, same synchronous @EventListener -- but a separate concern from it
(pipeline existence, not type-visibility grants).

## PipelineCategoryDecisionService

### `PipelineCategoryDecisionService`

Category decision pipeline evaluation -- the pipeline-model successor to the retired
CategoryRuleEvaluationService/StateCategoryDecisionService. Evaluates the item type's pipeline when it *watches* a
fact that actually changed in this entry (see WatchDerivation / PipelineSource.pipelineWatching)
against that item's own about-to-be-committed properties, and folds the resulting category
add/remove decision into the SAME ledger entry as the property change that triggered it -- called
from LedgerRegisterCoordinatorImpl.prepare(), BEFORE the ledger append, same slot the retired
mechanisms used and for the same reason (see that class's own git history).

A pipeline bound to this item's type but watching only facts that didn't change here is never
fetched, deserialized, or evaluated -- "bound to the type" and "relevant to this change" are
different questions, and only the second one gates execution.

registerStore doubles as PipelineEvaluator's FactResolver -- a CountedPredicate whose
subject steps off a link (e.g. "do any of this item's photos have a portfolio in state X") now
resolves through the same real register reads every other traversal in this class already uses,
rather than ContextResolver's own still-standing StepToLink gap (reading a link's own properties,
not stepping past it to an item) throwing UnsupportedOperationException.

### `PipelineCategoryDecisionService#categoriesUnder(UUID, Pipeline)`

References: docs/ntrloc-changesets-plan.md step 5.7

### `PipelineCategoryDecisionService#heldByPipeline(UUID)`

Replays this item's committed ledger history to learn which categories it holds because its pipeline gave them -- an
add records one, a remove (by this or any other source) clears it. Categories held manually, or not held at all, never
appear here: this service only ever touches what the pipeline itself previously asserted. Until 2026-12-27 each
category was attributed to a pipeline id, from when a type could have several pipelines; with one pipeline per type
the id only let a pipeline saved under a new id orphan the categories it had given.

## PipelineEvaluator

### `PipelineEvaluator`

Walks a pipeline's carrier graph from Start to End, resolving each carrier block's Gate (if any) via
SignalEvaluator and applying its own transform to the carrier flowing through it. A block fed by
more than one Route merges every incoming carrier by union before applying its own transform
(Route's own comment: "fan-in... is just implicit carrier merge"); End is the union of every
carrier that ever arrives there -- the pipeline's final category decision for this item.

## PipelineReach

### `PipelineReach`

References: docs/ntrloc-pipeline-links-plan.md step 2

## PipelineRefIds

### `PipelineRefIds`

A pipeline editor names the blocks and conditions it adds by refIds -- new-block-N, new-condition-N
-- until they're saved, as the browser doesn't make ids. One refId can turn up anywhere in a save:
a block's or condition's id, a gate's pins, a route's ends, the layout's position keys and the
edge keys built from them ("new-block-1->...", "group-new-condition-3"). This gives each refId one
new id and puts it in every place, values and keys alike, before the save is read as a Pipeline.

## PipelineService

### `PipelineService`

References: docs/ntrloc-changesets-plan.md Phase 3, docs/ntrloc-changesets-plan.md step 5.6

### `PipelineService#onSchemaApplying(SchemaApplyingEvent)`

References: docs/ntrloc-schema-evolution-plan.md

### `PipelineService#requireKnownProperties(Pipeline)`

References: docs/ntrloc-schema-evolution-plan.md

## PipelineSource

### `PipelineSource`

Where category decision pipelines bound to a given item type come from. Deliberately separate from
Pipeline itself, which carries no item-type binding of its own -- the binding lives wherever a
pipeline is stored, not in the pipeline graph.

Scoped by watched facts, not just item type: a pipeline bound to an item type that doesn't watch
anything in changedFactIds has no reason to run (see WatchDerivation) -- pushing that filter into
the source itself (a single indexed lookup against each pipeline's precomputed watch set, for the
one real implementation, CategoryDecisionPipelineStore) means a mutation never pays to walk,
deserialize, or evaluate a pipeline it was never going to fire.

## WatchDerivation

### `WatchDerivation`

Derives a pipeline's watch set directly from its signal graph -- not separately authored. Revises
the original design (explicit, admin-declared watches, never derived) now that a pipeline's signals
are a fully typed Context graph the admin already built deliberately, block by block: deriving
watches from that graph is just reading back out exactly what was already, consciously authored,
not inferring from looser logic the way the original "never derived" decision was guarding against.

The atomic unit is each individual "thing" referenced anywhere in any condition's subject chain -- a
specific property, link, or state machine, by id -- not the chain as a whole: a change to any one of
them is independently a reason to re-run the pipeline. `each` doesn't matter for identity: it's
about how a step gets consumed within one particular chain, not what's being referenced. See
"Pipeline-level watches" in the category decision pipeline design notes.

### `WatchDerivation#ITEM_CREATED`

Reserved sentinel, not a real property/link/state-machine id -- stands for "this item was
just created." Added only when a pipeline has no signal blocks at all (see derive() below): a
pipeline built from nothing but unconditional category actions (e.g. a bare <set> with no gate)
can never be triggered by a fact change, since it doesn't reference any fact, but it still
needs exactly one trigger to ever run -- item creation. A pipeline that has a real condition is
never touched by this, even one whose own watch set happens to come out empty (e.g. a bare
Self subject with no steps) -- that pipeline was deliberately gated on something, just not on
anything WatchDerivation can currently identify, which is a different situation from having no
gate at all and must not be papered over by this sentinel.

### `WatchDerivation#collectPredicateWatches(Predicate, Context, Set)`

Walks a predicate's own tree collecting every *effective* subject at any depth -- a leaf value
predicate's own subject, or (when it has none) whatever it would inherit from its parent; a
TotalityPredicate/CountedPredicate's own effective subject, plus everything nested inside it,
each resolving the same way. Self (or an entirely absent chain) contributes nothing, same as
collectReferencedIds below.

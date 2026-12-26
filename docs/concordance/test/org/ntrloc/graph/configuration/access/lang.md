# org.ntrloc.graph.configuration.access.lang (tests)

Comments moved out of this package's code: the originals of what was cut or reworded there, and pointers into the
design documents. See [the concordance README](../../../../../../README.md).

## InMemoryFactResolver

### `InMemoryFactResolver`

A simple in-memory FactResolver fake -- a small graph of items, each with its own properties and
current states, connected by named link perspectives. Pure, no database, used by every test in
this package that needs multi-instance traversal (ContextResolverTest, SignalEvaluatorTest,
PipelineEvaluatorTest) without paying for a real register. Production traversal is
RegisterStore's own job; this exists purely to keep this package's own tests as fast
and dependency-free as the rest of it.

## SignalBlockTest

### `SignalBlockTest`

Pins down the arity table from "Conditions: reading facts" / "Object shape": Condition is exactly
one predicate, ConditionGroup needs 1+ conditions (one is a group still being built), TotalityPredicate
needs 1+ sub-predicates (one is a group still being built), CountedPredicate wraps exactly one
sub-predicate and its subject must actually iterate something. Every Condition carries its own pin
id; ConditionGroup has none of its own, only its Conditions do; TotalityPredicate/CountedPredicate
never have a pin at all, since they're predicates nested directly, not separately-pinned blocks.

## SignalEvaluatorTest

### `SignalEvaluatorTest#aCountedPredicate_withTwoNestedEachSteps_reproducesTheLivePhotographerScenario()`
At `UUID photosPerspective = UUID.randomUUID();`

The exact shape the live Photographer category-decision pipeline authored: self -> photos
(each) -> portfolios (each) -> state machine, subPredicate STATE_EQUALS with no subject of
its own (inherits the per-(photo,portfolio)-pair resolved state directly), countPredicate
"count > 0". This is the scenario that threw UnsupportedOperationException in production
before this round of work.

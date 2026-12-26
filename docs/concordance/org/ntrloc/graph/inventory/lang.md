# org.ntrloc.graph.inventory.lang

Comments moved out of this package's code: the originals of what was cut or reworded there, and pointers into the
design documents. See [the concordance README](../../../../README.md).

## PredicateEvaluator

### `PredicateEvaluator`

In-memory evaluation of a stored predicate against a single already-loaded item -- used to check
a transition's guard at execution time (RegisterStore.compile is the other
consumer, and only produces SQL). Guards are property/state predicates only (Predicate permits no
link leaf), so this needs just the item's name-keyed property values plus its current state per
machine.

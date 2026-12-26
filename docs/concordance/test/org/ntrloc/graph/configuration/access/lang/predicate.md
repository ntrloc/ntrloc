# org.ntrloc.graph.configuration.access.lang.predicate (tests)

Comments moved out of this package's code: the originals of what was cut or reworded there, and pointers into the
design documents. See [the concordance README](../../../../../../../README.md).

## PredicateTest

### `PredicateTest`

Spot-checks the split-vs-collapsed shape, not every one of the ~40 leaf types individually: string
operators stay split (one class per operator, real type-safety risk), while number/date/list-
aggregate operators collapse to one fielded class with an operator (no such risk once you're
comparing a plain number or date). See "Conditions: reading facts" / "Object shape" in the design
notes for the full reasoning.

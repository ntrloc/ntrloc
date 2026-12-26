# org.ntrloc.graph.configuration.access.lang.predicate

Comments moved out of this package's code: the originals of what was cut or reworded there, and pointers into the
design documents. See [the concordance README](../../../../../../README.md).

## CountedPredicate

### `CountedPredicate`

Replaces CountedSignal -- wraps exactly one sub-predicate, evaluated repeatedly (once per instance
of a to-many relationship via an `each` step somewhere in its own subject), and compares how many of
those evaluations fired against how many ran, via an ordinary predicate (`count > 0`, `all matched`,
etc.). This is how any/all/arbitrary-threshold quantification over a to-many link is expressed -- not
as separate quantity kinds, just different thresholds on the same count. The wrapped sub-predicate
can itself be a TotalityPredicate or another CountedPredicate, nested arbitrarily deep.

Unlike every other predicate, `subject` here is required, not optional -- there's nothing sensible
to inherit "repeat this per instance of ___" from if nothing names the to-many relationship at this
level.

`counts`: which instances are counted, those whose sub-predicate holds (PASSING, the default when null) or those
whose doesn't (FAILING) -- "all of them" is no instance failing, `count = 0` over FAILING.

## Predicate

### ``

Split per base type only where the operator set carries real type-safety risk (string, list
membership/presence, boolean, state machine, identity); collapsed to one fielded class wherever
every operator is safely interchangeable (number, date, and any list/link reduced to a size, count,
sum, avg, min, or max -- all of which are themselves just numbers or dates). See the category
decision pipeline design notes, "Conditions: reading facts" / "Object shape", for the full reasoning.

Every predicate -- a leaf value test, a TotalityPredicate, or a CountedPredicate, no exceptions by
kind -- carries its own `subject`, nullable, inherited from whatever contains it when absent (the
enclosing Condition, or an enclosing TotalityPredicate/CountedPredicate's own effective subject).
This is what lets two predicates nested in the same group address two different properties (see
ConditionGroup's own comment), and what makes a TotalityPredicate/CountedPredicate's sub-predicates
meaningfully composable instead of all being forced to share one subject declared only at the top.

A predicate never has an output pin of its own -- only a Condition does (see Condition's own
comment); TotalityPredicate/CountedPredicate nest other predicates directly, never by reference to a
separately-pinned block.

@JsonSubTypes lists every concrete leaf directly, skipping the intermediate sealed interfaces
(StringPredicate, NumberListPredicate, etc.) -- those exist for Java-level type safety among
PredicateEvaluator's own dispatch, but no field anywhere in this model is ever declared as one of
them (always the bare Predicate), so there's nothing for a second JSON discriminator level to do.

## TotalityPredicate

### `TotalityPredicate`

Replaces CompoundSignal -- any/all/none across 1..n sub-predicates, each itself any predicate kind
(value, totality, or counted -- nests arbitrarily deep). Named for reflecting how *fully* the
totality of its sub-predicates was satisfied (ALL = completely, ANY = at least partially, NONE = not
at all) -- deliberately not "boolean predicate," which would collide with the existing
BooleanPredicate (IsTruePredicate/IsFalsePredicate, a value predicate testing a boolean-typed
subject -- an unrelated concept that happens to want the same word).

subPredicates is ordered deliberately: evaluation proceeds left to right and short-circuits as soon
as the quantity's result is determined, the same way ordinary boolean short-circuiting works
anywhere else -- see SignalEvaluator. Minimum 1, as for ConditionGroup: one sub-predicate combines
nothing, but it's where a group starts in the editor, before more are added.

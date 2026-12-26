# org.ntrloc.graph.configuration.access.lang

Comments moved out of this package's code: the originals of what was cut or reworded there, and pointers into the
design documents. See [the concordance README](../../../../../README.md).

## CarrierBlock

### ``

Carrier blocks: pushed into, never pulled. Every one of these carries a real carrier field (or, for
Start/End, exactly one side of it) and never reads a fact directly -- that's the signal domain's
job entirely. The only point of contact between the two domains anywhere in this model is a carrier
block's own Gate (AddCategories/RemoveCategories/SetCategories/Select's `gate`, Filter's `signal`) -- a list
of condition pin ids plus a Quantity, never the reverse. See "Category actions: carriers and virtual
blocks" in the design notes.

### `CarrierBlock#id()`

Every carrier block's own id doubles as both its carrier-in address (when it appears as a
Route target) and its carrier-out address (when it appears as a Route source) -- there's only
ever one of each per block, so one id suffices for both roles. Start has no carrier-in and End
has no carrier-out, but each still has the one id it actually uses. Select is the one exception
to "only one of each" -- its own id is still its primary carrier-in/out, but each of its rows
(AddCategories) has an additional carrier-out address of its own; see Select's own comment.

## Condition

### `Condition`

Replaces Signal. A condition is the pipeline's only mechanism for turning a fact, or combination of
facts, into a single boolean a decision step can act on -- see the category decision pipeline design
notes, "Conditions: reading facts". Always wraps exactly one predicate; its own output is a pure
passthrough of that predicate's result, never a separate computation.

`subject` is nullable -- DRY-only; inherited from whatever contains this condition when absent. A
top-level condition with no subject of its own resolves against Self (the item the pipeline belongs
to), the same root default signals always had.

`id` is this condition's own output pin's identity -- what a carrier block's `gate` field (a UUID)
resolves against, whether this condition sits standalone at the pipeline's top level or nested inside
a ConditionGroup.

`otherwiseId`, when set, is a second output pin: it holds exactly when the condition doesn't (an item with nothing
to read included). Null: no such pin.

## ConditionGroup

### `ConditionGroup`

Replaces PredicateSignal. Groups 1..n conditions that share a declared (or implicit) subject but are
independently consequential -- each condition keeps its own output pin, since each is a full
Condition in its own right. No row-wrapper type needed (the old PinnedPredicate is gone): a Condition
already carries everything a grouped entry needs -- its own output, its own optional subject, its own
predicate.

No id of its own, and no output pin but the optional otherwise below -- every condition inside it already has
its own. ConditionGroup's entire value is authoring convenience, not expressive power: everything it
can do is already reachable with N independent top-level Conditions; it just saves repeating a shared
subject across them (e.g. "firstName is not null" and "length > 10" both read against one declared
"property: firstName"), or simply keeps related conditions together visually. <switch> (a condition
group with exactly two conditions, IsTruePredicate and IsFalsePredicate, sharing one subject) is a
highly specific instance of this shape, not a concept of its own.

`otherwiseId`, when set, is the group's one pin of its own: it holds exactly when none of its conditions does, as a
Select's Otherwise. Null: no such pin.

## Context

### ``

A context is where a signal reads relative to: empty (Self) is the item the pipeline belongs to,
and every other variant is one step away from wherever it's nested, wrapping its own continuation.
StepToStateMachine has no `next` -- it's structurally terminal, so "a state machine leads somewhere
else" is impossible to construct rather than a rule enforced elsewhere. `each` on the three
steppable variants marks whether a to-many step is iterated (correlated per instance) or flattened;
see the category decision pipeline design notes, "Conditions: reading facts", for the full reasoning.

## ContextResolver

### `ContextResolver.Instance`

One leaf reached by walking a Context chain, flattening every `each` step along the way --
itemId is the item the chain was actually standing on when it produced value, which is what a
CountedPredicate's own subPredicate/countPredicate need when THEY declare a fresh subject of
their own (rather than inheriting): that fresh subject resolves relative to *this* item, not
the pipeline's original root. See CountedPredicate's own comment and SignalEvaluator's own
evaluateCountedPredicate for how this gets used.

link: the link the chain ended on, or on one of whose properties -- what a fresh subject resolves from at this
instance instead of an item (see atLink); null when it ended on an item or an item's fact.

### `ContextResolver#resolveInstances(Context, UUID, Map, FactResolver)`

The multi-instance-traversal counterpart to resolve() above -- always returns a list, flattening
one branch per instance at every `each` step and continuing deterministically (asserting at
most one target) through a non-each step. A chain with zero `each` steps anywhere always
returns exactly one Instance (or zero, if a deterministic step along the way had nothing to
step to -- a dead branch, not an error): this is a strict superset of what resolve() answers,
kept as a second method rather than a replacement so every existing self-property-only caller
(and its tests) keeps working completely unchanged.

itemId/itemProperties is the item the chain is CURRENTLY standing on -- the pipeline's own root
on the first call, and whatever item a prior StepToItem landed on for every recursive call
after that. facts answers everything beyond that one item's own already-known properties.

## End

### `End`

Exactly one per pipeline, revising an earlier version of this doc that allowed any number -- a
pure carrier sink (carrier-in, no output), the union of every carrier that ever arrives here. The
carrier *is* the decision, which only holds unambiguously if there's exactly one place it could be;
a diagram may still draw this icon more than once for legibility, but every drawn instance refers
to this same singleton.

## FactResolver

### `FactResolver`

The seam between this package's pure, dependency-free predicate/condition model and real register
data. ContextResolver.resolveInstances calls back into this for everything it can't answer from
the single properties map a caller already has in hand: every other item reached by stepping off
a link perspective, that item's own properties, and its current state in a given state machine.
Implemented by a real, DB-backed adapter in production (RegisterStore itself) and by a
simple in-memory fake in tests -- this package itself never talks to a database, same as every
other class in here.

A StepToLink stands on an item's links themselves (linksOf), to read their own properties
(propertiesOfLink) or go on to the item at the far end.

## Filter

### `Filter`

Structurally distinct from AddCategories/RemoveCategories/SetCategories, not just a variant: no category ids
at all (it never touches the carrier's content), and `signal` is mandatory rather than optional --
a Filter with no signal would just be a meaningless straight wire, so forcing one keeps it from
existing in a degenerate form, same principle as TotalityPredicate/ConditionGroup requiring 2+.
Kept named `signal`, not `gate` like every other carrier block's optional point of contact, precisely
because it isn't optional here -- the name itself signals that distinction.
Always fires and always produces a carrier -- never conditionally skipped -- passing its carrier
through unchanged when the signal is on, or producing an empty carrier (same sink-and-become-a-
source role as SetCategories, just with an empty category set) when it's off. No transform either way,
purely binary. An empty carrier merges as a no-op wherever it ends up, which is how a path
"terminates without changing anything" with no dedicated terminal/stop-here node needed.

## Gate

### `Gate`

A carrier block's own point of contact with the signal domain -- zero or more condition pin ids
(whether each sits standalone at the pipeline's top level or nested inside a ConditionGroup),
combined by quantity into the single boolean that decides whether the block fires. Always a real
list, never a single id: a gate was always going to be able to combine more than one condition
directly (see UNCONDITIONAL below for why a single id is just the trivial case of this, not a
separate shape), without needing a TotalityPredicate wrapping them purely to produce one combined
pin -- that mechanism solves a different problem (see Quantity's own comment).

conditionOutputPinIds empty means unconditional -- always fires, regardless of quantity (quantity is
meaningless with nothing to combine, so it's never consulted in that case; this is a deliberate
special case, not vacuous-ALL/vacuous-ANY truth, to keep "no gate" unambiguous no matter what
quantity happens to be set to).

## Pipeline

### `Pipeline`

One category decision pipeline. Start/End are dedicated fields, not entries in carrierBlocks -- that
makes "exactly one start, exactly one end" true by construction rather than a count someone has to
check. topLevelSignals holds every Condition/ConditionGroup a carrier block's Gate can actually
reach -- a ConditionGroup's own conditions are listed inside it, not separately here, but each still
has its own addressable id (see Condition's own comment). No watches field: watches are derived from
the signal graph, not separately authored -- see WatchDerivation.

Validates eagerly, at construction, that every Gate's condition pins and every Route id actually
resolve against this pipeline's own graph. Deeper structural checks (every carrier block reachable
from start, every path reaching end) are a separate concern -- see PipelineValidation -- since they
need real graph traversal, not just a lookup.

## PipelineLayout

### `PipelineLayout`

Where a pipeline's own diagram places each of its elements, keyed however the editor names its
nodes -- a carrier block's id, Start/End's, a Condition's, or a key of the editor's own for a node
with no id (a ConditionGroup's). Deliberately separate from Pipeline itself
(see CategoryDecisionPipelineStore's own comment): this is the "how it's drawn" layer, stored
alongside the pipeline it describes, never embedded in or read by anything that evaluates one --
same split BPMN itself draws between a <process> and its <bpmndi:BPMNDiagram>.

No validation against the pipeline's own ids here or anywhere server-side -- a stray entry for a
since-deleted element, or a missing one for a newly added element, is cosmetically inert, never
behaviorally dangerous, so the editor that writes this owns keeping it in sync rather than the
server policing it. Revisit if that ever proves unworkable in practice.

edgeBends: one admin-adjusted value per edge, keyed by the same edge key the diagram itself uses
(e.g. "<outputPinId>-><inputPinId>", "signal:<pinId>=><ownerId>") -- the editor's own auto-routed
orthogonal path always has exactly one adjustable bend (a vertical run's own x, or a backward
detour's own lane y; see categoryPipelineLayout.js's orthogonalPath), so one number per edge is
enough to override it. Absent for an edge the admin never touched -- the editor computes its own
default bend the same way it always has.

## PredicateEvaluator

### `PredicateEvaluator`

Pure value-testing: given a Predicate and the value ContextResolver resolved for it, returns
whether it holds. Knows nothing about how the value was resolved (own property, a traversed
link, a list aggregate, a state machine's current state) -- that's ContextResolver's job, built
up scenario by scenario as the evaluator grows. selfId is only read by IdentityPredicate, which
compares an already-resolved entity id back against the pipeline's own root item.

## Quantity

### `Quantity`

How much of a set of booleans needs to hold -- ALL = completely, ANY = at least partially, NONE =
not at all. Shared by two structurally different mechanisms that both need the same vocabulary: a
TotalityPredicate combines several *predicates* nested inside one condition's own fact-reading
(producing that condition's single boolean); a Gate combines several already-resolved *condition*
pin values to decide whether a carrier block fires. These operate at different layers (predicates
that haven't resolved to a condition yet, vs. conditions that already have) and never substitute for
each other -- Quantity is just the one concept both of them need, standalone rather than nested
inside either, since nesting it in one would wrongly imply the other borrowed it.

## ReadPaths

### `ReadPaths`

References: docs/ntrloc-pipeline-links-plan.md step 2

## Route

### `Route`

Pipeline-level carrier connectivity, kept as a flat list separate from the block definitions
(which are inherently tree-shaped -- TotalityPredicate/CountedPredicate embed their sub-predicates
directly). One entry per carrier source: outputPinId is a CarrierBlock's own id (used as its
carrier-out address), and inputPinIds are the CarrierBlock ids it feeds (each used as a carrier-in
address). Fan-out (one source, many targets) and fan-in (several sources feeding one target, which
is just implicit carrier merge) both fall out of this for free -- no combining node needed for
either. Signal wiring (AddCategories.gate, Filter.signal, etc.) never goes through Route: a signal
gate is a direct UUID reference to a Condition's own pin id (whether standalone or nested inside a
ConditionGroup), resolved by pull, not by a pushed route.

## Select

### `Select`

A real carrier block, not a virtual/sugar one -- it has a genuine carrier input and output of its
own, pushed into like every other carrier block. Routes one shared carrier input to several
independently-consequential branches (adds), each an ordinary AddCategories with its own ordinary gate
-- nothing special about how a row fires, it's the exact same mechanism any standalone AddCategories
already has. Each row's AddCategories.id() doubles as that row's own carrier output pin, addressable by
Route the same way any other carrier block's id is (see Pipeline/PipelineEvaluator) -- something
downstream can wire to NATURE's own output specifically, not just Select's primary one.

`gate` is the block's "if", as on every other carrier block: while it doesn't hold, the Select isn't
evaluated, so no row adds anything. id() is this block's own primary pin, both carrier-in and the
carrier-out every CarrierBlock has, and it is (Otherwise): it passes carrierIn on exactly when no row
matched (including when the Select wasn't evaluated), and is empty otherwise. Otherwise has no gate
of its own.

Every row is fed the same carrier Select itself received -- a broadcast, not something an admin
wires with an explicit Route (see PipelineEvaluator): nothing ever routes to a row from outside.

separateOutputs (absent: true): each row has its own output, as above. Without, the Select has one
output only, id(): the carrier with every matched row's categories added (unchanged when none matched,
or the Select wasn't evaluated), and its rows can't be routed from.

## SetCategories

### `SetCategories`

Same shape as AddCategories/RemoveCategories, but discards whatever carrier it receives entirely and
replaces it outright -- simultaneously a sink for its predecessor's carrier and a fresh source for
whatever follows, functionally a second implicit Start sitting mid-pipeline. Its carrier-in is
still mandatory for structural completeness (no dangling paths) even though the value received
never affects the output. No fork/join restriction: that concern assumed a procedural
execution-order model this architecture never had -- SetCategories only ever looks at its own single,
always-well-defined incoming pin, regardless of what any other branch is doing. See "Category
actions" in the design notes for the full reasoning.

## SignalBlock

### ``

Either of the two signal-block kinds. Pull-evaluated, never pushed into -- a signal block has no
input pin of any kind, not even a gate; it's a pure, self-contained computation over its own
Context/Predicate(s), evaluated only because something downstream needs its value. See "Conditions:
reading facts" / "Pull, not push" in the category decision pipeline design notes.

Replaces the old four-kind split (Signal/CompoundSignal/CountedSignal/PredicateSignal) now that
any/all/none and "counted" are predicate kinds, not separate wrapping blocks -- see Predicate's own
comment. A Condition always has exactly one output pin; a ConditionGroup has none of its own (each
contained Condition has its own).

## SignalEvaluator

### `SignalEvaluator`

Evaluates one specific signal pin (a Condition's own id, whether it sits standalone at the
pipeline's top level or nested inside a ConditionGroup) to a boolean, searching a pipeline's
topLevelSignals for whichever condition owns that id. This is the "pull" side of the signal domain
-- a carrier block's gate calls in here only when it actually needs the value, never the other way
around.

### `SignalEvaluator#evaluateCondition(Condition, Context, Scope, UUID, FactResolver)`

inherited is the subject a standalone condition has nothing to inherit from (null), or the
enclosing ConditionGroup's own subject. scope is where the current evaluation is rooted -- the
pipeline's own root item at the top level, or (once evaluateCountedPredicate starts enumerating
instances) whichever item or link one of those instances landed on; selfId never changes, and is only ever read by IdentityPredicate to
compare an already-resolved id back against the pipeline's true root.

### `SignalEvaluator#evaluateCountedPredicate(CountedPredicate, Context, Scope, UUID, FactResolver)`

The mechanism CountedPredicate always needed and never had: enumerate every instance cp's own
subject reaches (flattening each `each` step along the way -- see ContextResolver.resolveInstances),
evaluate subPredicate once per instance, and test the fired count against countPredicate.
subPredicate/countPredicate "inherit" cp's own subject the same way any nested predicate
inherits an enclosing one when it declares none of its own (Predicate's own universal-subject
rule) -- except here, inheriting means "use this specific instance's own already-resolved
value directly," never "re-walk the shared, still-multi-valued chain again." That's what keeps
each instance's evaluation correlated to that one instance instead of the whole enumerated set.

### `SignalEvaluator#evaluateAtInstance(Predicate, Instance, UUID, FactResolver)`

A predicate with no subject of its own is tested directly against this one instance's already-
resolved terminal value (no further Context resolution needed or possible -- that value IS the
answer this instance produced). One that declares its own subject resolves it fresh, rooted at
this instance's own item -- e.g. a CountedPredicate nested inside another's per-instance scope,
stepping further from "the current photo" rather than flattening from the top (see
CountedPredicate's own comment on why getting this right is what makes correlation work).

### `SignalEvaluator#evaluateQuantity(Quantity, List, Predicate)`

Shared by TotalityPredicate's own sub-predicates and a carrier block's own Gate -- both combine
a list of booleans by ANY/ALL/NONE, evaluated lazily one at a time via `test`, short-circuiting
as soon as the quantity's result is determined, the same way ordinary boolean short-circuiting
works anywhere else. java.util.function.Predicate is fully qualified here deliberately, to avoid
colliding with this package's own Predicate.

## StepToItem

### `StepToItem`

Step to the item on the other end of a link -- either as a continuation from a StepToLink (the
link's "target"/"link target"), or directly from an item context, skipping the link itself (the
"linked item" shortcut, for when the link's own properties don't matter). Both land in the same
kind of context afterward; this one type covers both paths. `each` marks whether a to-many link is
iterated or flattened.

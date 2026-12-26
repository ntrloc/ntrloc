# org.ntrloc.graph.inventory.item.ledger

Comments moved out of this package's code: the originals of what was cut or reworded there, and pointers into the
design documents. See [the concordance README](../../../../../README.md).

## BinaryLinkCreateEntry

### `BinaryLinkCreateEntry`

References: docs/ntrloc-binary-space-plan.md §5.3

## CategoryAttribution

### ``

A category change always comes from exactly one source -- a person acting directly
(ManuallyAppliedCategory) or the category decision pipeline (PipelineAppliedCategory) -- never more
than one at a time in a given ledger entry. Modeling this as a sealed interface with per-source
variants, rather than one record with optional fields, makes each source's required fields
actually required.

## Conformance

### `Conformance`

References: docs/ntrloc-schema-evolution-plan.md

## ItemCreateEntry

### `ItemCreateEntry`

properties is keyed by property id (schema_property.id), never by name -- names are mutable
(UpdatePropertyDefinitionMutation can rename a property), so a name-keyed entry would silently
disconnect from what it actually refers to after a rename. The ledger must survive that. Same
id-not-name rule for initialStates (state machine id -> state id) and initialCategories.

initialStates/initialCategories exist alongside properties, not folded into it, because creation
is just the starting point of the same three facets ItemUpdateEntry carries as deltas --
properties, state, and categories were never really three different kinds of "item change," just
three facets of one.

conformance: the structural revision the item is created at (docs/ntrloc-schema-evolution-plan.md decision 13),
stamped by the coordinator as it prepares the entry; null until then.

Rebuild through the with* methods, never the constructor from accessors: a field added here is then carried
along rather than silently dropped.

### `ItemCreateEntry`

Null-normalizing compact constructor -- every real construction site already passes Map.of()/
Set.of() for an empty facet, never null, but a ledger entry stored before initialCategories
existed (or any payload simply missing a key) deserializes a missing Map/Set field as null,
not empty (Jackson gives records no per-field default). Every reader of these facets assumes
"non-null, possibly empty" -- see ItemUpdateEntry's own callers -- so normalizing here, once,
is safer than requiring every reader (present and future) to null-check first.

## ItemLinkCreateEntry

### `ItemLinkCreateEntry`

References: docs/ntrloc-marker-admin-ui-design-notes.md, docs/ntrloc-schema-evolution-plan.md

## ItemLinkUpdateEntry

### `ItemLinkUpdateEntry`

References: docs/ntrloc-marker-admin-ui-design-notes.md, docs/ntrloc-schema-evolution-plan.md

## ItemUpdateEntry

### `ItemUpdateEntry`

properties is a diff keyed by property id, not name (see ItemCreateEntry): an absent key
leaves that property unchanged, a null value clears it. stateChanges is the same kind of
sparse delta, one entry per state machine actually transitioning (an absent machine id is left
alone). categoriesAdded/categoriesRemoved are set deltas, not a wholesale replacement -- unlike state
(one value per machine, so "replace" and "diff" are the same operation), an item can carry
several independent categories, and two different writers touching different categories in the same
transaction must not be able to clobber each other by each submitting "the new complete set."

stateMachinesEnded is the counterpart to stateChanges for the END pseudostate: the listed
machine ids are removed from the item's _state entirely (the item stops participating), rather
than moved to a new current state. No tombstone -- re-entry via START is valid, so "ended" and
"never started" are the same register shape.

One entry, four optional facets -- not four entry types -- because a coincident change (say,
a state transition that also adjusts a property) shows up as one ledger row with multiple
populated facets, which is a much stronger and more legible signal of relatedness for an admin
reading the ledger than two separate rows correlated only by a shared transaction_id.

conformance: a property write's conclusion about the item's structural revision (docs/ntrloc-schema-evolution-plan.md
decisions 12-13), stamped by the coordinator as it prepares the entry; null for an entry that writes no properties.

## LedgerPropertyHistoryService

### `LedgerPropertyHistoryService.PropertyHistoryEntry`

displayName is resolved best-effort at read time, not stored -- a user's display name can
change after the edit it's shown against, and this always reflects the current one, same as
any other "who did this" attribution. Blank (not an error) if the actor no longer resolves
to a user (ledger_entry.created_by is NOT NULL now, see Part E, but a user row can still be
deleted after the fact).

## LedgerStoreWriter

### `LedgerStoreWriter`

References: docs/ntrloc-architecture-rationalization.md §2

### `LedgerStoreWriter#append(List, UUID, UUID, UUID, OffsetDateTime)`

Writes entries as UNCOMMITTED under transactionId. Not visible via readItemStream/
readLinkStream until commit(transactionId) is called. createdBy/createdDate are single
values for the whole batch, not per-entry -- everything appended together in one call came
from one mutate() request, so it shares one actor and one moment. createdDate is supplied
explicitly by the caller (not a DB-generated NOW()) so it can be the exact same value
threaded into the register row(s) this batch causes (LedgerRegisterCoordinatorImpl.prepare)
-- byte-for-byte identical provenance, not two independently-generated timestamps.
impersonatedBy: the admin who actually made the change on createdBy's behalf, or null when createdBy
made it themselves.

## ManuallyAppliedCategory

### `ManuallyAppliedCategory`

userId (security_user.id) is a payload-level attribution field, distinct from ledger_entry's own
created_by (Part E of docs/ntrloc-principal-enforcement-plan.md). In the only path that
constructs this today (ManualCategoryAssignmentService), it will equal the entry's own created_by,
since there's exactly one actor per call; kept per-category
rather than only read off the entry so a category's attribution stays self-describing even if a
future caller ever batches manual assignments from different actors into one transaction.
reason is mandatory, unlike a rule (whose own definition is the explanation) -- a person acting
directly has no other record of why.

# org.ntrloc.graph.configuration.schema.mutation

Comments moved out of this package's code: the originals of what was cut or reworded there, and pointers into the
design documents. See [the concordance README](../../../../../README.md).

## AddPropertyDefinitionMutation

### `AddPropertyDefinitionMutation`

Adds a new property under an existing parent -- an item type, a trait, a link type, or a
property group (parentKind says which, parentId is that parent's id). Same (kind, id) addressing
MovePropertyDefinitionMutation already uses for its target. controlledListId, when given, attaches
that existing list to the new property in the same step -- the property's id isn't known until
it's created, so a separate SetPropertyControlledListMutation couldn't name it.

## CreateControlledListMutation

### `CreateControlledListMutation`

Creates a first-class, reusable controlled list. Not tied to a property -- properties point at
it afterward via SetPropertyControlledListMutation. value/label are always strings on the wire
(coerced to the list's valueType by ControlledListService). refId is optional -- a
caller-assigned tag letting a SetPropertyControlledListMutation later in the same request
reference this not-yet-persisted list before it has a real id (mirrors ItemCreateMutation's own
refId for items/links).

## CreatePerspectiveDefinitionMutation

### `CreatePerspectiveDefinitionMutation`

References: docs/ntrloc-schema-evolution-plan.md

## CreatePropertyGroupDefinitionMutation

### `CreatePropertyGroupDefinitionMutation`

The payload for one new property group together with its full contents, embedded in a larger
create -- recursive, so a group's whole subtree can be created atomically in one mutation, the
parent always created first so every child is attached under its parent's real id (never a
placeholder). Normalized to empty lists rather than null so every consumer can iterate them
unconditionally. The standalone form is AddPropertyGroupDefinitionMutation.

## MovePropertyDefinitionMutation

### `MovePropertyDefinitionMutation`

Moves an existing property to a new parent -- an item type, a trait, a link type, or a property
group. The property's current parent is looked up server-side (SchemaStore.
findPropertyParent), not supplied by the caller, so a stale client can't move the wrong thing.
Storage is untouched: register/ledger values are keyed by property id, never by containment
path, so this only changes which parent column is set.

## RestoreDefinitionMutation

### `RestoreDefinitionMutation`

References: docs/ntrloc-schema-evolution-plan.md

## SetPropertyControlledListMutation

### `SetPropertyControlledListMutation`

Attaches a controlled list to a property, or detaches it (list == null). `list` is either a
NewControlledListReference (a list CreateControlledListMutation created earlier in this same
request, by its own refId) or an ExistingControlledListReference (a real, already-persisted
list id) -- see ControlledListReference's own comment. The list's valueType must match the
property's type (one of ControlledListValues.SUPPORTED_TYPES).

## UpdatePerspectiveDefinitionMutation

### `UpdatePerspectiveDefinitionMutation`

References: docs/ntrloc-schema-evolution-plan.md

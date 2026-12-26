# org.ntrloc.graph.inventory.item

Comments moved out of this package's code: the originals of what was cut or reworded there, and pointers into the
design documents. See [the concordance README](../../../../README.md).

## BinaryLinkRegister

### `BinaryLinkRegister`

References: docs/ntrloc-binary-space-plan.md §5.3

## BinaryLinkRegisterReader

### `BinaryLinkRegisterReader`

References: docs/ntrloc-binary-space-plan.md §5.3

## CategorySource

### `CategorySource`

References: docs/ntrloc-changesets-plan.md step 5.7

## ExplicitProjection

### `ExplicitProjection`

A projection already resolved against the schema: every name is an id, every permission is a plain
category condition, and every request error has already been raised. RegisterStore compiles it to SQL
against its own tables and trusts it as given. See docs/ntrloc-architecture-rationalization.md §5.1.

@param itemTypeIds        the item types whose rows are read (exactly one, until cross-type queries move here)
@param filter             which rows match
@param access             which rows the caller may see at all
@param termsFilters       facet selections; each narrows the rows, and every terms facet but its own property's
@param termsFacets        value counts per property, over the filtered rows
@param stateMachineFacets item counts per current state, over the filtered rows (terms filters don't apply)
@param sort               row order
@param page               which rows to return, or null for all
@param links              which links to return with each row, nested as deep as requested
@param linkAccess         which of those links the caller may see
@param count              whether to count the filtered rows; when it does and none match, no rows are read
@param categories         where items' categories come from, for access and for each row's categories
@param withhold           whether to leave out items withheld from users (WithheldItems): yes for a search; not for
                          an item read by its id

### `ExplicitProjection.LinkSelection`

References: docs/ntrloc-schema-evolution-plan.md step 4.6

### `ExplicitProjection.Condition.PropertyCompare`

References: docs/ntrloc-schema-evolution-plan.md

## RegisterStore

### `RegisterStore`

The register's storage: SQL against the register's own tables, and nothing else. It knows the
physical layout (one properties table per item type, JSONB keyed by property id, the states
document's shape) and never the schema. Writes arrive from the coordinator, the only writer.
Also the FactResolver category pipelines read current values through, and the keeper of each
type's table as the schema changes. Projections are RegisterQueryExecutor's.

### `RegisterStore#stageItemChange(UUID, Map, Map, Set, StagingContext)`

The only staging entry point for an already-existing item, regardless of how many ledger
entries (property update, state change, both) target it within one transaction. Deliberately
NOT split into separate "stage update" / "stage state change" methods: register_item rows are
swapped wholesale (never patched in place -- see commitItem), so each staging call reads
COMMITTED and inserts one new UNCOMMITTED row. Two independent staging calls for the same
item in the same transaction would each read the same stale COMMITTED row and produce two
competing UNCOMMITTED rows, which commitItem's single-row lookup can't resolve. The caller
(LedgerRegisterCoordinatorImpl.prepare) is responsible for merging every entry that targets a
given item within a transaction before calling this once -- this method has no way to detect
that on its own, and shouldn't need to.

propertiesDiff/stateChanges/stateMachinesEnded are all allowed to be empty (a change to only
one is the common case); at least one is expected to be non-empty in practice.
stateMachinesEnded removes those machines from the item's _state entirely (END pseudostate
reached) -- no tombstone, since re-entry via START is valid.

Deliberately deferred: stateChanges values are accepted unconditionally -- this does not check
that a given stateId is actually reachable from the item's current state via a defined
transition. Transition validity/guard enforcement lives in ItemWriteService.executeTransition.

### `RegisterStore#resolveMergedPropertiesById(UUID, UUID, Map)`

Merges an update's property diff onto the item's current committed properties, keyed by
property id (not name) -- what ContextResolver needs to evaluate a category decision pipeline's
own-property signals against this item's about-to-be-committed state. No name-resolution step
(unlike the now-retired DMN-input-map helpers this replaces), so an empty diff still needs the
current row read rather than skipping straight to an empty result.

### `RegisterStore#commitItem(UUID, UUID, UUID)`

References: docs/ntrloc-binary-space-plan.md §5.3

### `RegisterStore#keysToStrings(Map)`

The register's JSONB property columns are keyed by property id (stringified), never by name
-- ids are stable, names are mutable (renameable via UpdatePropertyDefinitionMutation), and a
register row has to keep meaning the same thing across a rename with zero data migration.
This is the write-side half of that: LedgerEntry already carries properties keyed by id, so
there's nothing to resolve here, just a key-type change for JSON (object keys must be
strings). The read side (propertyPathsByIdForItemType/ForLinkType, used via namesForIds) is
the mirror image, resolving back to names only at the point a client-facing response is
assembled -- see assembleProjectedItems and fetchPropertiesByRegisterItemId.

### `RegisterStore#onSchemaChange(SchemaChangeEvent)`

--- Schema change reactions ---

Each item/link type gets its own physical properties table (see tableNameFor/
linkTableNameFor), so that table has to be created the moment the type is defined (and is kept
when the type is removed, with its data) -- otherwise projection queries against a type created
after boot fail with "relation does not exist", since the static V1_0_0_1__baseline.sql Flyway
migration only creates the shared register_* tables once, for whatever types already
existed when it ran. Traits have no register-side table of their own (their properties live
in the owning item type's JSONB blob), so trait events are intentionally ignored here.

### `RegisterStore#createItemTypeTable(UUID)`
At `jdbcClient.sql(""`

states is keyed by state-machine id (stringified), mirroring properties' own id-keying --
see keysToStrings/propertyPathsByIdForItemType's comment. Each value is a small object
(currently just currentStateId, currentTransitionId later) rather than the state id
directly, leaving room to add fields without a column/shape migration. Only item types
have this column -- state machines are schema_state_machine.item_definition_id-scoped,
links can't have one.

## RegisterStoreWriter

### `RegisterStoreWriter`

References: docs/ntrloc-architecture-rationalization.md §2

## WithheldItems

### `WithheldItems`

References: docs/ntrloc-operational-problems-design.md §3.7

# org.ntrloc.graph.configuration.schema.list

Comments moved out of this package's code: the originals of what was cut or reworded there, and pointers into the
design documents. See [the concordance README](../../../../../README.md).

## ControlledListMutationApplier

### `ControlledListMutationApplier`

Applies the list-centric controlled-list mutations -- controlled lists are a first-class,
reusable schema element now, not a per-property appendage. (The property-keyed
ReplaceControlledListMutation still exists for API back-compat and is handled inline in
SchemaService.) refIdToListId/results are threaded through from SchemaService.applyMutations'
own batch walk: a CreateControlledListMutation that supplies a refId records its real id into
refIdToListId (so a SetPropertyControlledListMutation later in the *same* batch can resolve a
NewControlledListReference against it) and always appends to results (so the caller can learn
the new list's id either way, refId or not).

## ControlledListStore

### `ControlledListStore#removeList(UUID, UUID)`

References: docs/ntrloc-schema-evolution-plan.md

## ControlledListValues

### `ControlledListValues`

A controlled list's values, by the list's value type, in each form they take: as its value
column stores them, as the admin API shows them, and as canonical text -- what an item's value,
a facet's JSONB text or an editor's entry is compared by, whatever form it arrived in (2 and 2.0,
or the same instant at two offsets, are one value). DATE values are ISO dates and DATETIME values
ISO instants in UTC, which is how the API shows them too.

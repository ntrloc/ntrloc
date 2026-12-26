# org.ntrloc.graph.configuration.schema.view

Comments moved out of this package's code: the originals of what was cut or reworded there, and pointers into the
design documents. See [the concordance README](../../../../../README.md).

## SchemaContentResolver

### `SchemaContentResolver`

Raw-content resolution shared by SchemaAdminViewBuilder and SchemaCalculatedViewBuilder -- split
out of the single SchemaViewBuilder that used to build both projections, once that class grew
past Sonar's class-coupling limit (S6539) the same way it once absorbed most of SchemaService's
own coupling when it was first split out of that class (see this class's siblings' own comments).
Owns nothing about either view's shape; only how a container's own+inherited properties/groups
resolve from SchemaStore's raw rows.

### `SchemaContentResolver#appendSortableFields(List, List, String, List)`

Recurses through groups so a scalar leaf nested under one is sortable via its dot-separated
path (e.g. "dimensions.width"); a trait's contributions sit under its namespace group, so they
come out as "File.name" -- matching the dot-path resolution RegisterStore already
does for both ORDER BY and filter predicates, this just exposes it as a pickable option.
Groups themselves, and LIST/SET-cardinality properties at any depth, are skipped: neither has
a single scalar value to order by.

### `SchemaContentResolver#appendProjectableFields(List, List, String, List)`

Property-selection's own field list -- distinct from sortableFieldsFor's, and much simpler: a
leaf is always addressed by its own real dot-path, cardinality doesn't matter (unlike sorting,
selecting a LIST/SET property for return is perfectly meaningful). System fields are
excluded entirely, unlike sortableFieldsFor: they're item metadata, never entries in
ProjectedItem.properties(), so selecting one wouldn't restrict anything meaningful. Bare group
names (e.g. "dimensions", selecting the whole group) are a valid request today --
restrictToRequestedProperties accepts them -- but deliberately not enumerated here: this list
stays leaf-granularity to match the current flat, single-choice property-selection UI; offering
"select a whole group" is a separate, later UI question.

### `SchemaContentResolver#ownAndTraitContents(ItemRecord, Map, OwnerContents, Map)`

An item's own contents (definedIn = null) plus everything its directly-implemented traits
contribute, side by side at the top level and tagged with the trait each came from -- no
supertype involvement, used as the per-level building block for effectiveContents' chain walk.
A trait's members share the item type's one namespace (validation keeps their names from
colliding), so how a type is composed from traits never shows in a property's path.

### `SchemaContentResolver#effectiveContents(ItemRecord, Map, Map, OwnerContents, Map)`

Recursive: own+trait contents, plus the full supertype chain's effective contents walked
upward. Something inherited from a supertype is tagged with that supertype's name -- but only
if it isn't already tagged (i.e. it's genuinely that ancestor's own, not something *that*
ancestor itself inherited from a trait or a further ancestor), so the tag always names the
actual originating source, not just the immediate parent. A trait implemented at two levels of
the chain contributes its members once: anything already present by id is skipped.

## UserSchemaService

### `UserSchemaService`

References: docs/ntrloc-schema-evolution-plan.md step 5.4

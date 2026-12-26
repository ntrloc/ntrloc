# ntrloc-admin-ui/src/global/model

Comments moved out of this directory's code: the originals of what was cut or reworded there, and pointers into the
design documents. See [the concordance README](../../../README.md).

## CategoryModel.js

### `CategoryModel.js#LIVE`

References: docs/ntrloc-changesets-plan.md

## ControlledListValue.js

### `ControlledListValue.js#isControlledListValue`

A controlled-list-backed property whose list actually has labels projects as {value,label}
rather than a bare scalar (domain-graph-starter's ControlledListManager.getLabelsByValue /
RegisterPartitionManager.applyControlledListLabels) -- a list with no labels at all still
projects as a bare scalar, unchanged. This is the one shared place that recognizes that exact
shape, so every property-display/edit path (ItemPaneViewModel, PropertyTreeView,
flattenProperties) agrees on what counts as "a controlled-list value object" versus a real
nested property group, which also shows up as a plain object.

The two-key {value,label} shape is a deliberately narrow signature: a real schema group could
in principle define leaves literally named "value" and "label" and nothing else, which would
collide with this check. That's the same kind of reserved-shape tradeoff BINARY properties
already make with their own injected "id"/"url" keys.

## ItemTypeModel.js

### `ItemTypeModel.js#sortableFields`

sortableFields is what CollectionProjectionSpec.sortField/filter actually resolve against
server-side (see RegisterPartitionManager.resolveProperty) -- distinct from projectableFields
above, and the only list that's safe to offer for either control. `system` (itemId, createdAt,
...) is sortable via SYSTEM_SORT_COLUMNS but NOT filterable -- translatePredicate's
PropertyExistencePredicate/PropertyValuePredicate branches resolve straight against real
properties with no system-field fallback the way sort has -- so a filter property picker needs
to exclude `system` entries itself; a sort property picker doesn't.

### `ItemTypeModel.js#hasTrait`

item.traits is this type's own directly-declared traits (see SchemaAdminViewBuilder's own
traitIdsByItem lookup) -- unlike stateMachines/properties/links above, not resolved through a
supertype chain, but that's fine here: File is never inherited in this schema today, and nothing
about trait-checking couldn't be extended the same "effective" way later if that changes. By
name, same reasoning as hasStateMachines above.

### `ItemTypeModel.js#editablePropertyGroups`

Same { path, leaves } flattened shape ItemPaneViewModel.groupProperties produces for a *data*
object, but walked from the item type's own schema instead -- every property the type defines,
whether or not this particular item has a value for it, which is the whole point when editing
(see ItemPaneViewModel's own merge of this against an item's current properties). Same two-band
ordering (leaves before subgroups, each band alphabetical) for the same reason: direct values
read like a summary of a group before drilling into what it nests.

## LinkModel.js

### `LinkModel.js#toLinkDetails`

Every link is really two perspectives (one on each side) sharing a linkId -- this item type's (or
trait's) own side is right there in its own links map, but the *reverse* perspective's own
name/cardinality only exists on the target's own links map. Found by scanning it for whichever
entry shares this perspective's linkId but isn't this exact perspective (id differs) -- the id
check is what keeps a self-link (an item type linking to its own kind) from matching itself as
its own reverse. Only the first target is resolved for now -- a link naming more than one
possible target type is a real (if rarer) case this doesn't yet have a diagram for.

A symmetric link (both sides call it the same, e.g. Product's relatedProducts) has one perspective, shared
by the items at both ends: it has no reverse, and `symmetric` says so.

## PipelineModel.js

### `PipelineModel.js#LIVE`

References: docs/ntrloc-changesets-plan.md Phase 3

## ProblemsModel.js

### `ProblemsModel.js#problems`

References: docs/ntrloc-operational-problems-design.md §2

## SchemaCache.js

### `SchemaCache.js#cachedSchema`

The only thing in the app that knows GET /api/admin/schema exists, or that a "schemaChanged"
cluster event even exists -- every schema-related Model (ItemTypeModel, TraitModel, LinkModel,
ControlledListModel, StateMachineModel) builds its own shaped getters on top of useSchemaSnapshot
below, rather than each fetching/caching/subscribing to the schema itself. Fetched once, cached,
shared by every consumer -- and reloaded automatically whenever a schemaChanged event arrives, so
every subscriber updates together instead of each wiring its own SSE listener.

### `SchemaCache.js#cachedSchema`

Seeded from import.meta.hot.data when present (see the dispose handler below) -- a Vite HMR
update to this file re-evaluates all of this from scratch otherwise, resetting an
already-mounted SchemaView back to its initial 'loading' status forever (nothing re-fires its
mount effect to call load() again). Plain init values in production, where import.meta.hot is
undefined.

### `SchemaCache.js#getSchemaSnapshot`

Every per-concept Model's own hook subscribes on this too, separately from status -- load()
always reassigns cachedSchema to a brand-new object rather than mutating it in place (see its own
comment), so its identity alone is a true reflection of "the schema changed", the same way
SearchModel's own #items/#offset/etc. each get their own useSyncExternalStore subscription in
SearchPaneViewModel rather than one combined signal. status intentionally stays pinned at 'ready'
through a background reload (so an already-rendered tree isn't torn down), so it can't be the only
thing consumers watch for "there's new data" -- this is.

### `SchemaCache.js#load`
At `const isInitialLoad = cachedSchema === null`

Only the very first fetch should flip status to 'loading' -- a later reload (schemaChanged)
already has a working cachedSchema to keep showing while the new one comes in. Consumers key
their rendering off status, so leaving it at 'ready' throughout a background reload is what
keeps e.g. SchemaView's currently-selected item type and open tabs from being torn down and
rebuilt every time someone else edits the schema -- the new data just flows through to
whatever's already on screen once it arrives, same as any other re-render.

### `SchemaCache.js`

Dev-only: Vite HMR re-evaluates this module's top-level code (including the subscription above)
on every edit, but ClusterEventDelegate's own listener set is a separate module that doesn't get
reset alongside it -- without unsubscribing the old listener first, repeated edits pile up stale
listeners pointing at abandoned module instances instead of replacing the one that matters.
Handing cachedSchema/status/hasStartedLoading forward through import.meta.hot.data (read back at
the top of this file) is what lets the next module instance pick up where this one left off,
instead of resetting to 'loading' with nothing left to ever call load() again. All inert in a
production build, where import.meta.hot is undefined.

## UserSchemaCache.js

### `UserSchemaCache.js#cached`

The user schema (GET /api/schema/projection and /api/schema/create, or /api/sandbox/{id}/schema/... in a sandbox):
what may appear on what the user acted for -- or the admin themselves -- can read, and what they may create, by name.
Cached as { projection, create }; UserSchemaModel puts the two together. What a user sees and does
(Search, Inventory) is built on it; schema management uses the admin schema (SchemaCache). Reloaded when the
schema or anyone's access changes, when the user acted for changes, and when the tab enters or leaves a sandbox
or the sandbox's changeset changes (setUserSchemaSandbox, from WorkspaceContext).

## UserSchemaModel.js

### `UserSchemaModel.js#combine`

Shaped getters over the user schema (UserSchemaCache), by name -- the user schema has no ids. An
item type's `id` here is its name, so pickers built for the admin schema's types work unchanged.

Property groups come in the { path, leaves } shape the item pane's editors take: each leaf { name, type, cardinality,
usage, values, editable, value }, `values` being a controlled list's values when it has one. Only creating takes
them from here; editing what exists takes them from its own read (docs/ntrloc-schema-evolution-plan.md step 5.7).

## propertyTreeShaping.js

### `propertyTreeShaping.js#toPropertyTree`

Shared by ItemTypeModel, TraitModel, and LinkModel alike -- an item type, trait, and link all
carry the same own properties/groups shape on the wire (AdminPropertyDefinitionView /
AdminPropertyGroupView), so this cares only about that shape, not which kind of container it came
from. Unflattened -- which rows are visible (a group can be collapsed) and in what order is
PropertyTreeViewModel's concern, not this.

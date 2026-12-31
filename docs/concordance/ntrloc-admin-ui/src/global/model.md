# ntrloc-admin-ui/src/global/model

Comments moved out of this directory's code: the originals of what was cut or reworded there, and pointers into the
design documents. See [the concordance README](../../../README.md).

## CategoryModel.js

### `CategoryModel.js#LIVE`

References: docs/ntrloc-changesets-plan.md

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
comment), so its identity alone is a true reflection of "the schema changed", rather than one
combined signal. status intentionally stays pinned at 'ready'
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

## propertyTreeShaping.js

### `propertyTreeShaping.js#toPropertyTree`

Shared by ItemTypeModel, TraitModel, and LinkModel alike -- an item type, trait, and link all
carry the same own properties/groups shape on the wire (AdminPropertyDefinitionView /
AdminPropertyGroupView), so this cares only about that shape, not which kind of container it came
from. Unflattened -- which rows are visible (a group can be collapsed) and in what order is
PropertyTreeViewModel's concern (views/schema), not this.

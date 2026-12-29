# ntrloc-admin-ui/src/views/search/searchpane

Comments moved out of this directory's code: the originals of what was cut or reworded there, and pointers into the
design documents. See [the concordance README](../../../../README.md).

## SearchModel.js

### `SearchModel.js#SearchModel`

Owns this pane's search execution -- the only thing that talks to SearchDelegate. One instance
per pane (see SearchPaneViewModel), not a shared/global singleton like SchemaCache: each pane has
its own independent query and results, with nothing to share across panes.

Deliberately has no concept of "page" -- the wire protocol doesn't either (CollectionProjectionSpec
takes offset/limit; ProjectionResult returns totalCount, nothing else pagination-related). This
class owns exactly what the protocol owns: offset, limit, totalCount, and the itemTypeName of
whatever it last searched (so a later offset-only re-fetch knows what to re-run). "Page" is a
derived, presentation-only concept -- see SearchPaneViewModel's own pageable object.

Methods are arrow class fields (bound per instance at construction) rather than plain methods, so
they can be passed around detached -- e.g. straight to useSyncExternalStore -- and still resolve
private fields correctly instead of throwing on a missing `this`.

### `SearchModel.js#SearchModel`
At `search = (itemTypeName, propertyPaths, { sortField = null, sortDirection = 'ASC', filter = null, limit = DEFAULT_LIMIT }`

propertyPaths is an array of dot-paths, or null for "no restriction at all" -- passed straight
through to fetchProjection unchanged, matching CollectionProjectionSpec's own "null means all,
non-null (even empty) means only these" contract. Comes from SearchPaneControlsView's
property-selection tree, which can select whole branches, specific deep leaves, or a mix -- see
propertyTree.js/checkboxTreeSelection.js for what a selection actually means on the wire.

sortField/filter/limit are criteria, not persistent model state of their own -- same reasoning
as itemTypeName/propertyPaths above: SearchPaneControlsView(Model) owns the pending selection,
this only remembers whatever was last submitted (so a later offset-only re-fetch, via
fetchOffset, re-runs with the same criteria). null filter/sortField mean "none", matching
CollectionProjectionSpec's own contract.

## SearchPaneControlsView.css

### `SearchPaneControlsView.css`

 Matches .select's own box (ntrloc-ui-controls/select/Select.css) so it sits flush in height/style
with the Select dropdowns stacked above it inside the filter PopoverButton's own popover --
there's no shared Input control to reuse yet (only Filter's free-text search box, which is a
different, wider shape). Full width to match the Selects' own column inside that popover, not
the fixed width it had back when this sat inline in the row.

## SearchPaneControlsView.jsx

### `SearchPaneControlsView.jsx#SearchPaneControlsView`

Item-type select, property-selection tree, sort, and filter are each a Select-like PopoverButton
trigger (collapsed behind a closed, compact button until clicked -- a "Sort"/"Filter" button
that reveals its own options panel),
plus page size and the search button inline. Item type is a PopoverButton + OptionList rather
than a native <select>, specifically so its popup always opens below the trigger like the
others -- a native <select>'s own popup position is browser/OS-controlled (it tends to align
the selected option with the trigger instead) and can't be forced via CSS; closing it on pick
(rather than leaving it open until an outside click, the way Sort/Filter's multi-field panels
do) is handled via PopoverButton's render-children form, since there's only one thing to set.
Sort's own field/direction pickers are PopoverButton+OptionList too (nested one level inside
Sort's own popover), for the same reason and the same close-on-pick behavior -- Filter's
property/operator stay native <select>s for now since they weren't asked to change.
Sort is one property + direction; filter is a single condition -- property + operator + value,
no AND/OR/NOT nesting even though CollectionProjectionSpec.filter supports a full predicate
tree; a v1-scoped deliberate choice, not a missing feature. The property tree can select whole
branches, specific deep leaves, or a mix -- see propertyTree.js and checkboxTreeSelection.js for
what a selection actually means on the wire.

## SearchPaneControlsViewModel.js

### `SearchPaneControlsViewModel.js#FILTER_OPERATORS`

Operator labels for FilterOperator -- wire values are PropertyValuePredicate.Operator's own enum
names (see domain-graph-starter's Operator.java), unchanged here; only the label is for display.
LIKE is offered literally as "matches pattern" (ILIKE server-side) rather than auto-wrapped in
'%...%' as a "contains" operator -- the raw value is sent as-is, so a deliberate choice, not
a missing feature; the placeholder hints at the wildcard syntax instead.

### `SearchPaneControlsViewModel.js#propertySelectionSummary`

Owns this pane's item-type, property, sort, filter, and page-size selection -- the schema itself
comes from the shared global SchemaCache (fetched/cached/reloaded-on-change there, not here).
Sort/filter/page-size are v1-scoped deliberately narrow: single sort field (no multi-key sort),
single filter condition -- no AND/OR/NOT nesting even though CollectionProjectionSpec.filter
supports a full predicate tree; see Filter's own comment in SearchPaneControlsView for why.

## SearchPaneViewModel.js

### `SearchPaneViewModel.js#useSearchPaneViewModel`

Owns this pane's SearchModel instance -- search execution, delegate access, and response shaping
all live there now, not here. One model per pane, created once and reused across re-renders.

"Page" doesn't exist on the model (see SearchModel's own comment) -- it's derived here, the one
place that's allowed to know the model's raw offset/limit/totalCount are related to paging at
all. pageable is a distinct object (not merged into this hook's own return value) so anything
consuming it -- Pager -- only ever sees the minimal surface it actually needs, not this view
model's other concerns (results, runSearch, ...). No subscribe of its own: whatever re-renders
because of the useSyncExternalStore calls below already hands pageable's consumers fresh values
on every render, so Pager gets reactivity for free just by being a child in that render tree.

## propertyTree.js

### `propertyTree.js#ALL_PROPERTIES_KEY`

Turns a flat list of dot-notation property paths (e.g. "dimensions.widthCm", as returned
by ItemTypeModel.getProjectableProperties) into the recursive { key, label, children } shape
CheckboxTree expects, with one synthetic root node standing in for "everything."

The root is a real, meaningful choice, not just a UI convenience: checking it means "send no
properties restriction at all" (CollectionProjectionSpec.properties() === null) -- genuinely
different from checking every individual property currently visible, which would only cover
today's known fields, not ones added later. ALL_PROPERTIES_KEY is exported so callers can recognize
it without hardcoding the sentinel value themselves.

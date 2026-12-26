# ntrloc-admin-ui/src/views/schema

Comments moved out of this directory's code: the originals of what was cut or reworded there, and pointers into the
design documents. See [the concordance README](../../../README.md).

## DefinitionActions.jsx

### `DefinitionActions.jsx#DefinitionActions`

The top right of an item type's, trait's or controlled list's header: Edit, and for a saved one
Delete, which asks first and then deletes it straight away -- or, while editing, Cancel and Save.
`vm` is that editor's view model; `onEdit`, if given, starts editing in place of vm.startEditing.
`edit` / `remove` false leave out that part, for a view showing them in two places (an item type's
Edit is its Structure tab's, its Delete the whole item type's).

## PropertyTreeView.jsx

### `PropertyTreeView.jsx#PropertyTreeView`

Shared by the item type and trait editors' Properties tab and each link's properties. Each group
is a box of its own, nested inside its parent's, holding its own properties table and then its
subgroups -- so every button sits on the thing it acts on. One filter narrows the whole tree by
property name or description, hiding groups with nothing matching. `filter`, when given, comes
from a filter box the caller shows elsewhere (e.g. its card's header) rather than this one's own.
`heading`, when given, is shown at the top of the box -- and `collapsed` leaves only it showing.

`deletion` ({ isMarked, onToggle }), when given, puts edit and delete/undo buttons on every
property and group this container declares itself -- marking it for deletion rather than deleting
it outright; a group marked for deletion takes everything inside it along. `onEdit` opens the
editor on a property or group, and `onAddProperty`/`onAddGroup` add one at the top level (null) or
inside a group (its id). Anything inherited from a trait or supertype gets no buttons, and a
"(trait)" or "(supertype)" category linking there through onSelectTrait/onSelectItemType. Pending
edits (`edited` on a node) are flagged until they're saved.

## PropertyTreeViewModel.js

### `PropertyTreeViewModel.js#shapeLevel`

One container (the tree's top level or a group) ready to render: its own properties, then its own
subgroups, each alphabetical. `inherited` carries down from a trait's or supertype's group to
everything under it -- not declared by this container, so not this container's to change.
Filtering keeps only properties whose name or description matches, and drops any group with no
match anywhere inside it -- a group's own name never matches. Collapsing a group hides only its
own contents, never a nested group's collapsed state, and is ignored while filtering so every
match stays visible.

### `PropertyTreeViewModel.js#usePropertyTreeViewModel`

Shared by the item type and trait editors' Properties tab and each link's properties -- takes
whichever tree its caller already has rather than knowing where trees come from itself. Which
groups are collapsed, and the filter text, live here rather than in the Model layer: neither has a
counterpart in the schema, it's only how this view is looking at the tree it was handed. Starts
with everything expanded and no filter. `externalFilter`, when given, is a filter the caller
shows and owns itself, in place of this one's own.

## SchemaEditing.js

### `SchemaEditing.js#contentMutations`

The pending edits to an item type's or trait's structure -- its properties, groups, links and binary links -- as
one mutation batch; `owner` is { kind: 'ITEM' | 'TRAIT', id }. Deletes go first, so a name freed up
by one can be taken by another in the same save -- the server checks names as each mutation is
applied. Edits to a property that's since been deleted, or is being deleted here, are dropped.
Deleting a group deletes everything saved inside it first, since the server only deletes an empty
one; anything new added inside it is dropped. New properties and groups come after deletes and
edits, so they can take a name those free up; anything new inside a new group goes out as part of
that group's own mutation, and anything new on a new link as part of its CREATE_LINK. Property
edits and additions on a link being deleted are dropped along with it. Binary links work the same way as links.
The owner's own fields (its Overview) are the caller's to add.

### `SchemaEditing.js#SchemaEditorViewModel`

One item type's or trait's pending edits, held until Save or Cancel. Records only what changed on
top of the saved schema (see useItemTypeViewModel and useTraitViewModel, which lay these over the
schema models' data), so a live schema update from elsewhere still shows through anything not
edited here.

Each Overview change keeps the saved value it was made against (`base`). If someone else then
saves a different value for that same field, the field is in conflict until the user picks
theirs or keeps their own. A property's edits work the same way, as a whole: a conflict if
someone else changed that property at all. Traits are kept as additions and removals rather than a whole list, so
they merge with anyone else's trait changes instead of conflicting.

A plain class rather than hook state so SchemaViewModel can keep one per item type for as long as
the Schema view is mounted -- edits survive browsing other item types and coming back. Methods are
arrow class fields so they can be handed around detached, same as SearchModel's.

### `SchemaEditing.js#SchemaEditorViewModels`

Every item type's (or every trait's) SchemaEditorViewModel, created on first use. One subscription
covers them all, and getDirtyIds gives the ones with unsaved changes (for the sidebar list's
category).

Also the new ones not yet saved (drafts): each has a temporary id, starting with `draftPrefix`, and
starts out being edited. That id is the refId the server knows it by within the batch that creates
it. A draft is nothing but unsaved changes, so it always counts as dirty; Cancel discards it, and
Save creates it.

### `SchemaEditing.js#deleteDefinition`

The item type as it should currently be shown: saved data from the schema models with this item
type's pending edits laid over it, plus everything its views need to make more.
Everything an item type's and a trait's editors share: their properties, groups and links -- saved,
with pending edits laid over them, and the editors and buttons that change them. `owner` is
{ kind: 'ITEM' | 'TRAIT', id, name }; `savedTree` its property tree and `links` its links as the
schema models give them. `models` are the schema model lookups this needs, passed in so this stays
a plain function the callers' hooks can use after their own early returns.

Returns the conflicts among those edits, `mutations` to save them (see contentMutations), and
`view`: what the Properties and Links cards and the property, group and link editors need.
Deletes a saved item type, trait or controlled list right away -- not an edit held until Save --
and waits for the reloaded schema. Throws whatever the server refused it with.

## SchemaView.css

### `SchemaView.css`

 Sizing of schema-view-content's own child lives here since it's the container -- lets
ItemTypeDetailView/TraitDetailView's own TabView fill the remaining height so its content
area can scroll internally instead of growing the whole page. min-width:0 is the same fix
along the other axis -- without it, wide content (e.g. a zoomed-in state machine diagram)
would push this element (and everything above it) wider instead of letting its own
tab-view-panel's overflow:auto scroll it.

## SchemaViewModel.js

### `SchemaViewModel.js#useSchemaViewModel`

Selection lives in the URL, not plain component state -- every selection (an item type, a trait, a
controlled list) is a real sub-route (/schema/item-types/:id, /schema/traits/:id, ...),
pushed onto browser history like any other navigation, so the back/forward buttons walk through
exactly what was viewed -- including cross-references like a property group's "(via <trait>)"
link, which is just selectTrait like any other trait selection. Sidebar's own "Schema" nav link
remembers the last /schema/... path visited (see useSidebarViewModel), so switching away to
another top-level view and back still restores whatever was selected here.

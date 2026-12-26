# ntrloc-admin-ui/src/views/schema/item-type

Comments moved out of this directory's code: the originals of what was cut or reworded there, and pointers into the
design documents. See [the concordance README](../../../../README.md).

## AccessCategoriesView.jsx

### `AccessCategoriesView.jsx#AccessCategoriesView`

Two panes: a collapsible category list (own lock/collapse/float state, independent of the page
nav sidebar's) and a main area showing every category decision pipeline bound to this item type
(read-only; see CategoryPipelineView). There's no category-to-pipeline relationship decided yet
(a pipeline isn't owned by one category -- it's bound to an item type, and its own carrier blocks
can each reference several categories), so selecting a category here doesn't drive the main area yet.

### `AccessCategoriesView.jsx#AccessCategoriesView`
At `const [viewByItemTypeId] = useState(() => new Map())`

One remembered pan/zoom per item type, surviving CategoryPipelineView's own key={itemTypeId}
remount below -- this component (unlike that one) never itself remounts just because
itemTypeId changes (same instance across the whole accordion/tab's lifetime), so a stable Map
outlives switching away and back. useState purely for the stable identity (never calling the
setter -- mutated in place instead, via .set() in onViewChange below), not because its own
value needs to drive a re-render here: a useRef would do the same job, but reading ref.current
during render (for initialView below) is exactly the hazard that pattern warns against, where
this is just a plain object read. Deliberately separate from CategoryPipelineView's own
reset-on-remount state (edit mode, draft positions/edge bends) -- pan/zoom is just "where am I
looking," worth remembering, while a draft edit is real pending state nobody would want
silently following them to a different pipeline.

## AccessCategoriesViewModel.js

### `AccessCategoriesViewModel.js#useAccessCategoriesViewModel`

Item-type-scoped categories only (scopeKind === 'ITEM_TYPE') -- a category's scope determines which
item instances it's eligible to be assigned to, so a category scoped to a trait wouldn't belong
on any one item type's own panel (same reasoning as the old vanilla-JS admin UI's
categoriesForItem). Trait-scoped categories get their own panel on the trait editor when that's
built; not yet.

## CategoryDialog.jsx

### `CategoryDialog.jsx#CategoryDialog`

Create and edit share one dialog -- category is null for create, the category being edited
otherwise. Scope is fixed by the caller (whichever item type's Access Categories tab this was
opened from) and only ever shown as a readout, never editable here: a category's scope is what
its own grants are validated against, so changing it after grants exist would silently
invalidate them (same reasoning as the old vanilla-JS admin UI's edit dialog).

Deliberately NOT always-mounted the way ModalPopupView is (open/return-null) -- a plain confirm
dialog has no state of its own to worry about, but this one does (name/description), and the
caller only ever renders an instance of this while there's an active create-or-edit in
progress, so a fresh mount (fresh state) is exactly what reopening it for a different category --
or for create right after an edit -- needs.

## ItemTypeLinkView.jsx

### `ItemTypeLinkView.jsx#LimitsNote`

References: docs/ntrloc-schema-evolution-plan.md

### `ItemTypeLinkView.jsx#ItemTypeLinkView`

One link, as a box of its own: the arrow out to its target labeled above with this item type's
name for it, the arrow back labeled below with the target's (or, for a symmetric link, that both sides
call it the same), and then the link's properties --
shown and edited the same way as the item type's own, in a box with its own heading and filter.
The triangle folds the box down to just the arrows. An inherited link says where it comes from,
linking there, and can't be changed here. A binary link (`noun` 'binary link') has the one arrow, to the binary type
or trait it accepts.

`expanded`/`propertiesExpanded` and their toggles are owned by the caller, so they last while
browsing. onToggleDelete and onEdit, when given, add delete/undo and edit buttons for the link
itself; propertyEditing ({ deletion, onEdit, onAddProperty, onAddGroup }) makes its properties
editable, adding at their top level adding to the link itself.

## ItemTypeLinksView.jsx

### `ItemTypeLinksView.jsx#ItemTypeLinksView`

One ItemTypeLinkView per link. Which links, and which links' properties, are folded is kept by
the caller in `collapsed` (keys from linkKey/linkPropertiesKey), toggled with onToggleCollapsed,
so it lasts while browsing. Saved links start folded, down to just their arrows, so an item
type's links read at a glance -- so for them, linkKey's presence means unfolded. A new one starts
unfolded, ready for its properties. `deletion` ({ isMarked, onToggle }), when given, gives each of this
item type's own links a delete/undo toggle, `onEdit` an edit button, and `propertyEditing` makes
their properties editable (see ItemTypeLinkView). Binary links show the same way (`noun` 'binary link').

## ItemTypeRevisionsView.jsx

### `ItemTypeRevisionsView.jsx#RetiredMark`

A structural revision no item or link is at any more (step 5.3): nothing only it defines is offered to consumers.

### `ItemTypeRevisionsView.jsx#StillHeld`

Deprecated properties some item or link still holds a value for (step 5.3).

### `ItemTypeRevisionsView.jsx#PerspectiveRevisions`

One perspective's link-count revisions (step 4.6): how many of this type's items are at each.

### `ItemTypeRevisionsView.jsx#LinkTypeRevisions`

One link type's structural revisions (its properties, step 4.6): how many links are at each.

### `ItemTypeRevisionsView.jsx#ItemTypeRevisionsView`

References: docs/ntrloc-schema-evolution-plan.md

## ItemTypeTransitionsView.jsx

### `ItemTypeTransitionsView.jsx#ItemTypeTransitionsView`

References: docs/ntrloc-schema-evolution-plan.md

## ItemTypeViewModel.js

### `ItemTypeViewModel.js#overviewMutations`

The item type's own fields and traits as mutations, to follow its structure's (see
contentMutations). The display binary has its own SET_DISPLAY_BINARY, after the structure's mutations. Trait
removals go before and additions after, so a name freed up by one can be
taken by another in the same save. UPDATE_ITEM replaces every Overview field at once, so it's sent
whole, after EXPECT_ITEM: the server rejects the batch if those fields no longer hold what this
editor last saw, rather than overwriting someone else's change made since.

## LinkEditDialog.jsx

### `LinkEditDialog.jsx#DirectionFields`

References: docs/ntrloc-schema-evolution-plan.md

### `LinkEditDialog.jsx#LinkEditDialog`

Creates a link (`isNew`) or edits one: its two directions, this item type's own (`forward`) and
the target's way back (`reverse`, absent for a symmetric link), each with its name, description,
and how many items it allows. A new link from this item type to itself (`sourceId`) can be made
symmetric: both sides call it the same, so it has the one direction, shared -- chosen now, for good. Only a new link's target -- an item type or a trait -- can be
chosen, from `targetOptions`; `targetName` names the target with a given id. Properties are added once the link is in the
list, not here. As with PropertyEditDialog, Apply only hands the values back to the item type's
pending edits, and waits until everything is valid. Problems show once something has been
changed, not as soon as the dialog opens.

## PropertyEditDialog.jsx

### `PropertyEditDialog.jsx#PropertyEditDialog`

Creates a property (`isNew`) or edits one. Nothing here reaches the server: Apply hands the values
back to the item type's pending edits, which go out with everything else on Save. A saved
property's type can't be changed, since existing items already hold values of it; a new one's
can, and the type decides which cardinalities and controlled lists are on offer. A property must
have a name, so Apply waits for one. `controlledLists` is every list, as { id, name, valueType }.

## SchemaItemTypesViewModel.js

### `SchemaItemTypesViewModel.js#useSchemaItemTypesViewModel`

Alphabetical order is this view's own presentation concern, not baked into ItemTypeModel's plain
getItemTypes() -- unlike getConcreteItemTypes (sorted for a search-target picker), this list
includes abstract types too, since a schema editor needs to see and manage every item type, not
just the ones a search can target. New item types not yet saved (`drafts`) are listed alongside.
`nameTaken` says whether a new item type would clash with one already there, saved or not.

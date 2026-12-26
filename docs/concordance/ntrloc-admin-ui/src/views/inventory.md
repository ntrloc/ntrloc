# ntrloc-admin-ui/src/views/inventory

Comments moved out of this directory's code: the originals of what was cut or reworded there, and pointers into the
design documents. See [the concordance README](../../../README.md).

## GuidancePanel.jsx

### `GuidancePanel.jsx#GuidancePanel`

PROTOTYPE: guided assembly (docs/ntrloc-conformance-discussion-notes.md §50). What the changes on the
canvas still need before they can be saved, as the server says (/api/mutation/validate): each
requirement put as something to do, on the item it's about, with buttons for the ways the server offers
(link an existing item, create one, set a value), then any warnings: an item the user won't see once it's
saved, with what would keep it in sight. `guidance` is { ready, requirements, problems, warnings }.

Requirements name items as the request does: `$<refId>` for a new item on the canvas (its node id),
`$new` for one a way would create, an id for an existing item.

## InventoryCanvas.jsx

### `InventoryCanvas.jsx#InventoryCanvas`

Where items dropped from the search results sit, one node each, with lines for the links drawn
between them; and the binaries reached from them, as nodes of their own, with their binary links (`binaryLinks`) as
dashed lines. A node can be dragged to move it; clicking (not dragging) a node or a line selects it,
clicking the background clears the selection. Hovering a node shows a menu beside it: dragging an item's
link handle onto another item asks to link the two (onLinkNodes(fromId, toId)); hovering its expand
handle lists the node's links (perspectivesOf(node)), and clicking one brings in what it
links to (onExpand(node, perspective)).

The canvas pans and zooms like the other diagram editors: drag the background or scroll to pan,
ctrl/cmd + scroll (or pinch) to zoom around the pointer. `toolbar` floats over the top of the
canvas and stays put; `banner` sits under it; `footer` floats at the bottom.

## InventoryView.jsx

### `InventoryView.jsx#InventoryView`

References: docs/ntrloc-changesets-plan.md Phase 5

## InventoryViewModel.js

### `InventoryViewModel.js#useInventoryViewModel`

What's on the Inventory canvas, and the changes waiting to be saved there, all together in one
mutation request (save).

A node is an item or a binary, each on the canvas once, by its `id`: the item's or the binary's (both UUIDs, so they
never clash). An item node is { id, itemId, itemType, displayLabel, image, x, y }; dropping it again moves it. `image`
is the url of its display binary, when that's an image a browser can show (displayImageUrl), else null. A binary node
is { id, kind: 'binary', binaryId, binary, path, displayLabel, image, x, y }: `binary` as projected (its type, content
facts, provenance and properties), `image` its content when a browser can show it, and `path` how it was reached --
{ itemId, itemType, linkName, hops }, the item holding the binary it comes from, that item's binary link, and the
binary links followed from there -- since its content and its own links are read through that item.

A node for an item not created yet has `isNew`, a made-up id (also its refId in the request)
and `draft`, its properties as filled in so far, and `binaries`, the files it's to hold: each { key, link, file, binaryId,
failed, draft }, `link` the binary link's name, `binaryId` set once the file is uploaded (as soon as it's chosen, so
the guidance can check it), `draft` the link's properties.

A link is { id, from, to, fromType, fromName, toName, draft, saved, properties, edit, conformance, target }: from
and to are node ids, fromType the from node's type (fromType and fromName name the link in the user schema),
fromName and toName what each end of the link is called on its own side, draft the link's properties as filled in.
Until saved, it's waiting to be created. Once saved -- or brought in from the server (expand) -- its id is the
server's, `properties` are its values there, and `edit` and `conformance` are what the read of its item says of it
(docs/ntrloc-schema-evolution-plan.md step 5.7): its properties at its own revision, what this user may change, and
what it lacks for each newer revision. `target` is the revision an edit of it aims at (null: its own). A draft that
differs from its values is a change waiting to be saved (isChanged).

What may be set when creating an item or adding a link comes from the user schema (the create schema); editing a
saved link, from its own edit.

A binary link on the canvas -- an item's to a binary, or between two binaries -- is { id, kind: 'item' | 'binary',
from, to, fromName, properties }: read-only, as the server has it.

`selection` is { kind: 'node' | 'link' | 'binaryLink', id } or null. `errors` are what the server refused on the
last save, each with the node or link it's about (`subject`), when it says. `guidance` is what the
server says the changes still need before they can be saved (/api/mutation/validate), checked again
whenever they change: { ready, requirements, problems }, or null with nothing to save.

## LinkInspector.jsx

### `LinkInspector.jsx#LinkInspector`

References: docs/ntrloc-schema-evolution-plan.md

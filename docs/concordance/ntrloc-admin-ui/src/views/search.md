# ntrloc-admin-ui/src/views/search

Comments moved out of this directory's code: the originals of what was cut or reworded there, and pointers into the
design documents. See [the concordance README](../../../README.md).

## PaneView.jsx

### `PaneView.jsx#PaneView`

Shared shell for a pane in the search view: header (title + minimize/maximize/close) plus
whatever body content the caller provides as children. SearchPaneView and ItemPaneView both wrap
this rather than owning their own header markup -- neither knows or cares what the other renders.
`maximized` is owned by SearchViewModel (one pane at a time, see its own toggleMaximize) rather
than local state here, since SearchContentsView's own layout CSS needs to know which pane (if
any) is maximized to lift it above the rest -- see the data-maximized attribute and
SearchContentsView.css's own rule for it.

## PropertyTreeView.jsx

### `PropertyTreeView.jsx#PropertyTreeView`

Displays a projected item's (possibly nested) properties as a tree grouped by dot path, rather
than flattened to full dot-path/value rows (see flattenProperties.js, still used elsewhere) --
the shared ancestry a flat list spells out on every single row (e.g.
"dimensions.packaging.widthCm", "dimensions.packaging.heightCm", ...) only needs to be
said once, at the group it's nested under. Within a level, leaves come before subtrees (a
group's own direct values read like a summary of it, before drilling into its nested groups),
and each of those two bands is sorted alphabetically on its own -- independent of whatever order
the server returned them in, since insertion order isn't meaningful here.

## SearchContentsView.css

### `SearchContentsView.css`

 Grid, not flex-wrap: a wrapped flex line's cross-size (height, for this row-direction container)
is computed from its tallest item's content size regardless of min-height: 0 -- that override
only applies along the flex container's main axis (width here), a well-known flexbox asymmetry
Grid doesn't have. grid-auto-rows: 1fr correctly distributes this container's own definite height
across rows and lets a min-height: 0 item (pane-view) actually shrink to its track's size instead
of forcing the row to grow to fit its content.

### `SearchContentsView.css`

 Each track's floor is the wider of 400px and "half the row" -- on a narrow viewport that
still wraps to a single column same as plain minmax(400px, 1fr) always did, but on a wide one
it caps auto-fit at 2 columns instead of letting it keep packing panes in (3+ side by side was
too cramped) -- a third pane simply doesn't fit a half-width track, so it wraps to the next
row. The single 16px gap in the subtraction accounts for the one gap between 2 columns.

## SearchViewModel.js

### `SearchViewModel.js#useSearchViewModel`

Owns the set of currently-open panes -- the one thing SearchView itself needs to track. A pane is
either a search pane or an item pane (kind discriminates the two); SearchContentsView renders the
right component for each. Pane identity is a stable, ever-incrementing id (not array position), so
a pane's label/key never shifts if an earlier pane is later removed -- matches ntrloc-search.js's
own "Search {pane.id}" convention. maximizedPaneId is at most one pane at a time (a window-manager
"maximize", not a multi-select) -- null means none maximized.

### `SearchViewModel.js#useSearchViewModel`
At `function closeItemPanesFor(itemId) {`

Called after an item's own delete succeeds, from either a search result or an ItemPane's own
delete button -- an ItemPane is identified by which item it shows, not by the pane id a search
result has no way to know, so this filters on itemId rather than reusing removePane. Closes
every ItemPane showing this item, not just one -- "no dedup" on open (addItemPane's own
comment) means more than one can exist for the same item. Same maximized-pane hygiene as
removePane above -- one of the closed panes may have been the maximized one.

## flattenProperties.js

### `flattenProperties.js#flattenProperties`

Properties can nest (e.g. "dimensions.widthCm"), so this flattens to dot-path/value pairs for
display -- formatting doesn't matter yet, just showing everything a projection actually returned.
Shared by SearchResultItemView and ItemPaneView -- both display a projected item's properties the
same way. A {value,label} leaf (a labeled controlled-list value) is kept as-is, not descended
into -- see ControlledListValue.js's own comment on why that shape isn't a nested group.

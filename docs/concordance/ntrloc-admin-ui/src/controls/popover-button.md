# ntrloc-admin-ui/src/controls/popover-button

Comments moved out of this directory's code: the originals of what was cut or reworded there, and pointers into the
design documents. See [the concordance README](../../../README.md).

## PopoverButton.css

### `PopoverButton.css`

 A nested PopoverButton (e.g. Sort's own field/direction pickers) is a flex item in the column
above, which already stretches it to the popover's full width -- but the trigger button inside
it still sizes to its own label unless told to fill that stretched box too, so "name" and
"Ascending" end up different widths otherwise. Scoped to nested triggers specifically: a
top-level trigger (item type, Sort, Filter, ...) sits in search-pane-controls-view's own row,
not inside a popover-button-popover, so it keeps sizing to its own content as before.

## PopoverButton.jsx

### `PopoverButton.jsx#PopoverButton`

A Select-like trigger that reveals arbitrary content in a popover on click (a property tree,
Sort, Filter, item type, ...). Open/closed is this control's own internal state, never reported
outward -- whatever's inside the popover stays fully controlled from outside. `children` may
be a plain node (Sort/Filter's own multi-field panels, which should stay open until an outside
click since there's more than one thing to set) or a `({ close }) => node` render function, for
content like a single-select OptionList that should close itself immediately on pick -- the way
a native <select> does -- without this control needing to know anything about what "a pick" means.

`name` turns it into a form field: a FieldLabel above an underlined trigger, matching Input. Left
out, it stays a compact boxed button for toolbars (Sort, Filter, ...). Not `editable`, it shows
just its summary as plain text, the same as Input's view mode.

`icon` makes the trigger an icon-and-label button (like Button's ghost-secondary) instead of a Select-like
box: for an action that opens a picker ("Choose groups"), rather than a field showing its value.

The popover is placed against the window, so a scrolling ancestor can't clip it (see
useWindowAnchoredPopover).

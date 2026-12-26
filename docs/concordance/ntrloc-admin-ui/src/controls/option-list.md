# ntrloc-admin-ui/src/controls/option-list

Comments moved out of this directory's code: the originals of what was cut or reworded there, and pointers into the
design documents. See [the concordance README](../../../README.md).

## CheckboxOptionList.jsx

### `CheckboxOptionList.jsx#CheckboxOptionList`

Multi-select counterpart to OptionList (flat, single-select, closes its own PopoverButton on
pick) -- a controlled-list-backed SET/LIST property's own editor, where picking one value isn't
meant to close the panel, since picking more is the whole point. Shares OptionList's own list
shell (min-width/max-height/scroll) but not its button-per-row markup -- a checkbox needs its own
label/input pairing, not a single clickable row.

## OptionList.jsx

### `OptionList.jsx#OptionList`

A flat single-select list of options -- the non-hierarchical, single-select counterpart to
CheckboxTree (which is multi-select and recursive). Used inside a PopoverButton wherever a
custom dropdown needs to stand in for a native <select>: a native <select>'s own popup is
rendered and positioned by the browser/OS, not by CSS, so it can't be made to consistently open
below its trigger the way PopoverButton's own popover can (see ItemTypeSelect's own comment).

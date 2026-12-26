# ntrloc-admin-ui/src/controls/checkbox-tree

Comments moved out of this directory's code: the originals of what was cut or reworded there, and pointers into the
design documents. See [the concordance README](../../../README.md).

## CheckboxTree.jsx

### `CheckboxTree.jsx#CheckboxTree`

A generic checkbox tree -- knows nothing about properties, groups, or search. `nodes` is a plain
recursive shape ({ key, label, children?, disabled? }); `selectedKeys` is the set the caller
considers selected; `onChange(newSelectedKeys)` reports the set after a click. What a selection
means -- whether a branch covers what's below it, or a node implies what's above it -- is the
`selection` model's business (see checkboxTreeSelection.js). `defaultExpanded(node)` decides
which branches start open (all, unless given); after that, open/closed is local UI state.

## checkboxTreeSelection.js

### `checkboxTreeSelection.js#collectLeafKeys`

Selection models for CheckboxTree. A model decides what each node shows and what a click does:
  stateOf(node, ancestors, selectedKeys) -> { checked, indeterminate, implied, disabled }
  toggle(node, ancestors, selectedKeys) -> the new selectedKeys (a new Set)
selectedKeys holds only what was chosen; anything implied is worked out from it. `ancestors` are
root-first and don't include the node. A node with `disabled: true` can't be toggled in any model.

### `checkboxTreeSelection.js#collectLeafKeys`

Selecting downward (search's property tree): a selected branch covers everything beneath it.
selectedKeys may hold node keys at any mix of granularity (a
whole branch's own key, individual leaf keys, or both at once) -- toggling never invents automatic
consolidation (checking every child individually does not retroactively collapse into the parent's
key) or cascading "preserve bare keys at every intermediate level" logic: unchecking one leaf under
an already-broad selection flattens that one covering ancestor down to individual leaves once,
rather than fanning out sibling bare-keys at every level in between. Deliberately simple over
deliberately compact -- see the search feature's own notes on why.

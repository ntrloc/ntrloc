# ntrloc-admin-ui/src/controls/collapsible-card

Comments moved out of this directory's code: the originals of what was cut or reworded there, and pointers into the
design documents. See [the concordance README](../../../README.md).

## CollapsibleCard.jsx

### `CollapsibleCard.jsx#CollapsibleCard`

A bordered card with a title bar that collapses it down to just that bar. Unlike Accordion, each
card expands and collapses on its own, so several can be open at once. Controlled: the caller
owns expanded and onToggle. `actions` (e.g. a "New" button) sit at the far end of the title bar,
outside the toggle, so clicking one doesn't also collapse the card. `mark` ('modified' or 'reconcile')
shows the card holds a change in the current draft (ModifiedDot).

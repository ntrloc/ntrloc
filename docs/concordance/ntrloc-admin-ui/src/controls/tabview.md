# ntrloc-admin-ui/src/controls/tabview

Comments moved out of this directory's code: the originals of what was cut or reworded there, and pointers into the
design documents. See [the concordance README](../../../README.md).

## TabView.jsx

### `TabView.jsx#TabView`

A horizontal tab strip -- one section's view shown at a time, switched by clicking its tab.
Distinct from Accordion (vertical, every tab always visible as a full-width bar, the active
section's panel expands in place beneath it): TabView's tabs sit in a single row and only the
active section's view is ever rendered.

indent: space to the left of the first tab, 10px by default. borderStyle: 'full' (default,
today's only look -- a border around the whole content area) or 'top' (just the one rule between
the tab row and the content, no border around the content's other three sides). contentPadding:
the panel's own padding, 10px by default -- a section may carry its own `padding` instead (see
sections' own shape below), which wins over this default while that section is the active one.

sections: array of { key, label, view, padding?, mark? }. mark ('modified' or 'reconcile') shows the tab
leads to a change in the current draft (ModifiedDot).
padding is optional, per-section -- overrides
contentPadding for the panel only while that particular section is the active one, e.g. a section
whose own view already manages its own inset (full-bleed content, a diagram that wants to use
every pixel) can ask for 0 without changing what every other tab gets.

## TabViewModel.js

### `TabViewModel.js#useTabViewModel`

Owns which tab is active -- split out from TabView.jsx for the same view/view-model split used
elsewhere (e.g. useSidebarViewModel): keeps the state and its rules readable and testable
independent of the markup that renders them. Uncontrolled by default (own internal state), but
accepts an optional activeKey/onActiveKeyChange pair for a consumer that needs this tab to
survive somewhere TabView itself doesn't -- e.g. ItemTypeDetailView unmounting when the schema
editor's accordion switches to a different section and back.

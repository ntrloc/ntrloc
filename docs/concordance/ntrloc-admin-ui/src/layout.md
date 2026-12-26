# ntrloc-admin-ui/src/layout

Comments moved out of this directory's code: the originals of what was cut or reworded there, and pointers into the
design documents. See [the concordance README](../../README.md).

## ChooseChangesetDialog.jsx

### `ChooseChangesetDialog.jsx#ChooseChangesetDialog`

References: docs/ntrloc-changesets-plan.md step 1.6

## CloneChangesetDialog.jsx

### `CloneChangesetDialog.jsx#CloneChangesetDialog`

References: docs/ntrloc-changesets-plan.md step 5.8

## CloseDraftDialog.jsx

### `CloseDraftDialog.jsx#itemLine`

What applying would do (docs/ntrloc-changesets-plan.md Phases 2 and 3): who gains and loses what, the configuration
warnings it adds or clears, and how many items a changed pipeline would categorize differently (they move in the
background once it's applied, step 5.6). Read when the Apply dialog opens.

## DraftNoticeBar.jsx

### `DraftNoticeBar.jsx#DraftNoticeBar`

References: docs/ntrloc-changesets-plan.md step 5.5

## LayoutView.css

### `LayoutView.css`

 Formerly #root's rules in index.css -- LayoutView now owns its own outer shell instead of
relying on the page's mount point to establish it, since #root itself renders no markup of its
own (index.html's empty <div id="root">) and has nothing else that would need these.
Element selector, not a class: LayoutView's own root is a literal <layout-view> custom element
(see LayoutView.jsx), so its tag name alone is enough to target it.

### `LayoutView.css`

 height, not min-height: this needs to be a hard cap, not just a floor, or nothing below it
(however many levels of flex: 1; min-height: 0 deep) is ever actually clipped -- min-height
only stops things from being smaller than the viewport, it doesn't stop the whole page from
growing past it to fit oversized content, which defeats every internal-scroll region relying
on min-height: 0 further down the tree (see SearchPaneResultsView, whose own overflow: auto
had nothing to actually overflow *against* until this was capped).

### `LayoutView.css`

 Without this, a flex item's default min-height:auto lets it grow to fit its content
instead of respecting its allocated space -- exactly what's needed now that content
(SearchPaneResultsView) can genuinely overflow and should scroll internally instead of
growing the whole page. min-width:0 is the same fix for the other axis -- needed once
content can genuinely overflow horizontally too (a zoomed-in state machine diagram), or
the same default min-width:auto lets it grow the whole page wider instead of letting its
own descendant's overflow:auto (deep inside SchemaView's tab-view-panel) scroll it.

## NewSandboxDialog.jsx

### `NewSandboxDialog.jsx#NewSandboxDialog`

References: docs/ntrloc-changesets-plan.md Phase 5

## ReconcileDialog.jsx

### `ReconcileDialog.jsx#ROLE_CHOICES`

Everything live has done that this draft should know about (docs/ntrloc-system-model-notes.md §13.4,
§13.6), in two lists:
- Needs reconciling: group and membership changes in the draft that live has moved underneath, each
  item with its choices. The draft can't be applied until this list is empty.
- Changed in live: everything else live changed since the draft started, each acknowledged on its own.
Show goes to the place in Access it concerns. Group and membership items also show there, beside what
they're about; here they're listed with the same choices.

## SandboxCategoryNotice.jsx

### `SandboxCategoryNotice.jsx#noticeText`

References: docs/ntrloc-changesets-plan.md step 5.7

## SidebarViewModel.js

### `SidebarViewModel.js#useSidebarViewModel`

Owns the sidebar's own interaction state, kept out of Sidebar.jsx itself for the same
view/view-model split used elsewhere. The locked/collapsed/floating state machine itself now
lives in useCollapsiblePanel (shared with any other CollapsiblePanel usage) -- this composes
that plus the nav-specific bits (schemaPath/isSchemaActive) that don't belong in a generic
control.

### `SidebarViewModel.js#useSidebarViewModel`
At `const location = useLocation()`

The schema editor's own selection (which item type/trait is open) lives in the URL as real
sub-routes (/schema/item-types/:id, /schema/traits/:id) so browser back/forward can walk
through it -- see SchemaViewModel's own comment. That means the "Schema" nav link can't just
point at a hardcoded "/schema": remembering the last /schema/... path visited is what lets
switching away to Search and back still restore whatever was selected there.

## WorkspaceSwitch.jsx

### `WorkspaceSwitch.jsx#changesetChoices`

References: docs/ntrloc-changesets-plan.md Phase 5

## useChangesetChooser.jsx

### `useChangesetChooser.jsx#useChangesetChooser`

References: docs/ntrloc-changesets-plan.md

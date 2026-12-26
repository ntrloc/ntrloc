# ntrloc-admin-ui/src/views/search/itempane

Comments moved out of this directory's code: the originals of what was cut or reworded there, and pointers into the
design documents. See [the concordance README](../../../../README.md).

## ItemPaneBinariesModel.js

### `ItemPaneBinariesModel.js#nextAddedKey`

The binaries an item holds through each of its type's binary links (docs/ntrloc-binary-space-plan.md §5.3), and,
while editing, what changes: binaries to attach through a binary link -- a file to upload, or a binary already
stored (`existing`, the binary as projected) -- binaries to detach, and each link's properties. Each binary the item
holds is projected as the binary itself, with `link`: { linkId, properties }. The draft is
{ held: { linkId: { removed, draft } }, added: [{ key, link, file | existing, draft }] }, `draft` each link's
property draft (buildDraft). `groupsOf(link)` gives a binary link's property groups, each leaf marked editable as the
reader's rights on the item say (binaryLinkGroups).

## ItemPaneModel.js

### `ItemPaneModel.js#ItemPaneModel`

Owns this pane's single-item fetch -- one instance per pane (see ItemPaneViewModel), not a
shared/global singleton. Unlike SearchModel, there's no property/link restriction: an ItemPane
exists to show the *entire* item, so properties/links are left null (every property, every direct
link -- see ItemProjectionSpec's own contract), and states are requested too. What may be edited comes with every
single-item read (its edit), so permissions aren't asked for.
The raw ProjectedItem is stored as-is rather than narrowed into its own view-model shape -- unlike
SearchResultItemModel, nothing here is deliberately dropped.

## ItemPanePropertyGroupsEditView.jsx

### `ItemPanePropertyGroupsEditView.jsx#ItemPanePropertyGroupsEditView`

Edit-mode counterpart to ItemPanePropertyGroupsView -- same flattened-dot-path/grid shell, but
`groups` here is ItemPaneViewModel's schema-merged editableGroups (every property the type
defines, not just populated ones) and each leaf renders a controlled input instead of plain text.
Purely a renderer, same as the read-only view: draft state and the save diff live in
ItemPaneView/ItemPaneViewModel, not here.

### `ItemPanePropertyGroupsEditView.jsx#ControlledListPropertyInput`

A controlled-list-backed property is never free text -- the list itself is the only valid set
of values, so the editor is a picker over controlledList.values, not an <input> at all. SET/LIST
gets a checkbox multi-select (any number of the list's values); SINGLE gets the same
closes-on-pick single-select OptionList the item-type/sort-field pickers elsewhere already use.

A leaf from the user schema carries its list's values (`values`); one from the admin schema names
the list (controlledListId), whose values are fetched.

## ItemPanePropertyGroupsView.css

### `ItemPanePropertyGroupsView.css`

 Grid, not flex -- flex-wrap only lines up the items *within* one row; once any leaf needs to be
wider than the rest (a long name or value), every later item on that row, and every row after
it, drifts out of alignment with the rows above, which is what let cells visually overlap. A
grid with a fixed 160px column keeps every leaf aligned into real columns across every row
regardless of what's in any one cell. auto-fill + justify-content: start is what keeps a row of
2 leaves the same compact width as a row of 5 (same intent the old flex: none had) -- auto-fill
creates as many 160px tracks as the container has room for and leaves the unused ones empty
rather than stretching real content to fill them, and justify-content: start keeps those empty
trailing tracks after the real ones instead of redistributing space among them.

### `ItemPanePropertyGroupsView.css`

 Deliberately NOT grid-auto-flow: dense -- dense backfills an earlier row's leftover gap with a
later, smaller leaf that fits it, but which leaf ends up filling which gap depends on how many
columns the container currently has room for, which depends on the pane's own width. Resizing
the pane changes column count, which changes which gaps open up where, which reshuffles the
visual* order of same-sized leaves around the wide ones -- alphabetical one width, not another.
Plain "row" placement costs an occasional empty cell next to a wide leaf, but it's strictly
source-order: the same list, read top-to-bottom-then-left-to-right, regardless of pane width.
That stability matters more here than a fully gapless layout.

## ItemPanePropertyGroupsView.jsx

### `ItemPanePropertyGroupsView.jsx#ItemPanePropertyGroupsView`

Experimental alternative to PropertyTreeView, item-pane-only for now: rather than indenting each
nesting level, a group's full dot-path becomes a single header line, and that group's own leaf
values lay out as a wrapping row of compact columns beneath it. Purely a renderer -- the grouping
itself (order, path flattening) is ItemPaneViewModel's own groupProperties, not this component's
concern (see its own comment for why). Each leaf is the shared Input control, same one
ItemPanePropertyGroupsEditView uses in edit mode -- not `editable` here, so a leaf always renders
as plain text, never the underlined field.

## ItemPaneView.css

### `ItemPaneView.css`

 ItemPaneView is PaneView's only body child, so (unlike SearchPaneView, which has two children
needing different flex values) it owns its own top-level sizing here rather than leaving it to a
parent -- flex: 1 fills the remaining height below PaneView's header. overflow: auto remains a
safety net, but with tab-view itself now bounded below, TabView's own panel is where a tab's
content actually scrolls -- needed so the Preview tab's image has a real height to fill (see
ItemPanePreview's own CSS) rather than collapsing to its content size, same convention
ItemTypeDetailView.css already uses for its own TabView.

## ItemPaneView.jsx

### `ItemPaneView.jsx#ItemPaneContent`

References: docs/ntrloc-roles-plan.md E.2

### `ItemPaneView.jsx#ItemPaneContent`

References: docs/ntrloc-roles-plan.md E.3

### `ItemPaneView.jsx#ItemPaneContent`
At `const sections = [`

Properties/Links/States/Categories used to be always-visible, independently collapsible/plain
sections; a tab view reads better now that each has real content worth its own screen space --
only one needs to be visible at a time. States is omitted for an item in no state machine (the
user schema doesn't say which types have them). Preview is the same kind of omission, and -- unlike every other tab -- goes
first when present, since it's the thing most worth seeing immediately for a file whose content
a browser can actually render. Properties itself is the flattened dot-path/grid layout
(ItemPanePropertyGroupsView) rather than PropertyTreeView's indented tree -- an item-pane-only
experiment for now; search results still use the indented tree. While editing, that tab swaps to
ItemPanePropertyGroupsEditView, fed editableGroups (schema-driven -- every property the type
defines, not just the ones groupedProperties' data-only walk happens to find set) instead.

### `ItemPaneView.jsx#ItemPaneContent`

References: docs/ntrloc-schema-evolution-plan.md

### `ItemPaneView.jsx#ItemPaneContent`
At `export function ItemPaneLinkConformance({ conformance, toMeet }) {`

A link behind its link type's latest revision (step 4.6) says so under its target, with what it lacks.

## ItemPaneViewModel.js

### `ItemPaneViewModel.js#useItemPaneViewModel`

One ItemPaneModel per pane, created once and reused across re-renders -- same convention as
useSearchPaneViewModel. itemTypeName/itemId are fixed for the pane's lifetime (an ItemPane always
shows one specific item), so the load effect only re-runs if those ever actually change.
groupedProperties/editableGroups are derived here (not left to the view) so
ItemPanePropertyGroupsView/ItemPanePropertyGroupsEditView stay dumb map-over-groups renderers --
same view/viewmodel split SearchPaneControlsViewModel's own summary strings already use.

### `ItemPaneViewModel.js#editTargets`

References: docs/ntrloc-schema-evolution-plan.md step 5.7

### `ItemPaneViewModel.js#groupProperties`

Flattens a (possibly nested) properties object into an ordered list of { path, leaves } groups:
one entry per level that has its own direct leaf values, path being that level's full dot-path
(null for the root level, which gets no header of its own -- there's nothing to say "this is the
top" that isn't already obvious). Within a level, leaves are listed before descending into its
subgroups, and both bands are sorted alphabetically on their own -- the same two-band ordering
PropertyTreeView already uses (direct values read like a summary of a group, before drilling into
what it nests), just flattened into a list of groups instead of recursive JSX.

### `ItemPaneViewModel.js#WIDE_TEXT_THRESHOLD`

A leaf whose *name* doesn't fit comfortably on one line, or whose formatted display text simply
doesn't fit comfortably in one fixed-width grid column, spans two columns instead of wrapping
onto several cramped lines -- see ItemPanePropertyGroupsView.css's own comment on the grid this
feeds into. 20 is an approximate character count, not a measured pixel width -- there's no cheap
way to know a leaf's actual rendered width before layout, so this is a heuristic, not an exact
fit. Tuned against real EXIF property names (PascalCase, so heavier on wide capital letters than
typical prose): at 160px, ~20-21 characters is roughly where a name starts wrapping onto a
second line instead of fitting on one -- e.g. "formatDescription" (17) fits, "PhotographicSensitivity"
(23) wraps.

Deliberately NOT keyed off cardinality/Array.isArray alone -- a SET/LIST property's *value* can
still be short ("WEDDINGS, NATURE" is 16 characters, well under the threshold below), and forcing
every multi-valued property to span two columns regardless of its actual formatted length is
what previously starved this grid of row-sharing opportunities: with stable (non-dense, see
ItemPanePropertyGroupsView.css) placement, an unnecessarily-wide leaf sandwiched between two
ordinary ones forces both onto their own separate rows instead of letting the narrow one before
it share a row. The formatted-text check below already widens a leaf whose *actual* combined
value is long, which is the only time a multi-valued property genuinely needs the extra room.

### `ItemPaneViewModel.js#buildDraft`

Seeds an edit form's draft state from editableGroups' current values -- every editable leaf gets
a defined entry so each <input> is controlled from the moment edit mode opens, never undefined on
the first render. A controlled-list-backed SET/LIST keeps its real array (the checkbox picker's
own selected-values shape); a free-text SET/LIST instead joins into one comma-separated string
(the plain-text editor's own shape, parsed back apart in buildPropertyDiff). BOOLEAN becomes a
real boolean for a checkbox; everything else keeps its raw value, or '' when unset.

### `ItemPaneViewModel.js#draftValue`

References: docs/ntrloc-schema-evolution-plan.md step 5.7

### `ItemPaneViewModel.js#buildPropertyDiff`

Builds the nested properties diff ItemUpdateMutation expects: only leaves whose draft value actually
differs from the item's current value, nested back into the same group shape the server's own resolveGroupValue walks. A field emptied back to
nothing sends null (the protocol's own "clear this property" sentinel) when the property
currently has a value, and is left out entirely when it was already unset -- there is no
meaningful change to report in that case.

## conformancePhrases.js

### `conformancePhrases.js#element`

References: docs/ntrloc-schema-evolution-plan.md step 5.6

# ntrloc-admin-ui/src/views/schema/item-type/category-pipeline

Comments moved out of this directory's code: the originals of what was cut or reworded there, and pointers into the
design documents. See [the concordance README](../../../../../README.md).

## CategoryPipelineInspector.jsx

### `CategoryPipelineInspector.jsx#TestEditor`

A condition's test at path within its whole test (see pipelineDraft's predicateAt): a single test,
which can be moved into a group of its own, or a group -- all, any or none of its tests, each one
of these again. context: what a test reads unless it reads its own. onRemove: its group's remove
button (none when it's the group's last test).
scope: within a counting condition, the items or links it counts ({ items, start }: their chain from the pipeline's
item, and what each is -- see SubjectPicker's start), which this test's subject and context are relative to; null
elsewhere.

## CategoryPipelineView.css

### `CategoryPipelineView.css`

 This diagram's own fixed palette -- deliberately independent of the host app's --bg/--code-bg
light/dark tokens (see the design discussion this was built from). Colors are the "where to look"
cue for an admin, so they're kept explicit and local to this component rather than aliased from
app-wide tokens that could drift for unrelated reasons. The canvas itself has no background of its
own (see .category-pipeline-diagram-scroll below) -- only a block's own interior is painted.
-- mp-carrier-amber: pins, Start/End, carrier-flow edges, category-content chips -- the carrier
domain (categories actually being added/removed/set).
-- mp-signal-yellow: a top-level Condition/ConditionGroup's own node/pins, and the dashed
reference edges from one of its pins to every gate that reads it -- the signal domain (facts
being read, never pushed; see CategoryPipelineView.jsx's own comment on SignalReferenceEdge).
-- mp-subject-green / mp-predicate-magenta / mp-test-blue: three chip/box styles a Condition's own
text renders as (see TextChip, PredicateBox) -- a subject (what's being read, e.g.
"property: genres") is filled green; every predicate's own box (see PredicateBox) is an unfilled
magenta outline, one step dimmer than full opacity so a deeply nested box doesn't outweigh the
outer node itself; a predicate's own test -- what it's tested against, whether that's a predicate
box's own test pill ("= APPROVED", "any match") or a <select>/ConditionGroup row's own branch
caption ("= NATURE", same content, just read inline next to a row instead of inside a box) -- is
unfilled light-blue, kept distinct from the magenta box it sits inside so the two don't visually
merge. A different set of colors from the carrier/signal split above on purpose: this distinction
is about a chip's own grammatical role, not which domain (carrier vs. signal) it belongs to.

### `CategoryPipelineView.css`

 Fills the whole display area -- an infinite canvas (see the ViewModel: pan/zoom move an SVG
viewBox window, not this element's own scroll position), so overflow stays hidden rather than
auto; there's never anything here for the browser's own scrollbars to react to. user-select:none
is needed because a real mouse drag starting over any of the diagram's <text> content would
otherwise begin a native text-selection gesture instead of a pan (see the ViewModel's
onPointerDown for the other half of this fix).

### `CategoryPipelineView.css`

 Every predicate's own box (see PredicateBox in CategoryPipelineView.jsx) -- a standalone Condition's
root predicate, and recursively, every nested sub-predicate a CountedPredicate/TotalityPredicate
wraps. Magenta border -- the same color a predicate's own test chip used to render in before the
box/pill split (see .mp-test-chip-rect below), now reserved for "this is a predicate's own
container" instead; one step dimmer than a fully-opaque border so a deeply nested box doesn't read
as more prominent than the outer node itself.

### `CategoryPipelineView.css`

 TextChip's own three pill styles (see CategoryPipelineView.jsx) -- what a Condition's own subject
reads as (a <select>'s "property: X" header, a Condition's "linked item: X" line), what a
<select>/ConditionGroup row's own branch caption reads as ("= NATURE"), or what a predicate box's
own test reads as ("= APPROVED", "any match"). A subject is filled so it reads as the anchor/source
of the phrase; the other two stay unfilled so they read as a qualifier attached to something else,
never competing with it for visual weight. 'predicate' and 'test' share the same light-blue border
(mp-test-blue) -- a row's own branch caption and a predicate box's own test are the same kind of
content (a leaf predicate's own comparison text), just read in two different places -- kept as two
CSS classes rather than one only because they're reached from two different layout call sites
(selectRowLayout/signalRowLayout vs. placePredicateBox), not because they're meant to look
different.

### `CategoryPipelineView.css`

 An edge's own single adjustable bend -- only rendered while the diagram is in edit mode (see
CategoryPipelineView.jsx's EdgeHandle), same as a node's own cursor:move signals it can be dragged.
Neutral white rather than either edge color, since one handle shape serves both a carrier and a
signal edge -- the cursor (ew-resize/ns-resize) is what actually tells an admin which way it
moves, not the handle's own color.

### `CategoryPipelineView.css`

 The one edge whose own bend handle is actively being dragged (see CategoryPipelineView.jsx's
isDragging) -- plain white, overriding whichever domain color (amber/yellow) it'd normally have,
so it's unambiguous which line is actually moving under the cursor. Stacked after
.mp-signal-edge-path/.mp-edge-path in source order so this wins on specificity ties without
needing !important.

## CategoryPipelineView.jsx

### `CategoryPipelineView.jsx#PIN_ARROW_HALF_WIDTH`

A carrier input's own arrowhead outline, and the smaller filled one every carrier edge's own
terminus draws to nest inside it -- see Pin's own `shape="arrow"` and PipelineEdge below. Both
always point the same way (+x, rightward) and never need to rotate: every edge this diagram draws
enters horizontally by construction (see orthogonalPath), the same invariant that makes a fixed
carrier-input pin shape meaningful in the first place. Symmetric (same half-width ahead of and
behind cx,cy), not just anchored at the same point -- a triangle's own visual weight sits toward
its wider back edge, not its tip, so an asymmetric one (tip further from cx than back) wouldn't
actually look centered on the pin even while technically sharing its anchor; this does.

### `CategoryPipelineView.jsx#Pin`

A pin: ring + dot, the same bullseye motif as End, scaled down -- see CategoryPipelineView.css.
variant: 'signal' recolors it amber->yellow for a Condition/ConditionGroup's own pins, the same
domain split the carrier/signal edge colors already make. shape: 'arrow' replaces the bullseye
with a hollow right-pointing triangle instead -- a carrier block's own input port only (never an
output, never a signal pin), giving carrier flow an explicit direction beyond "left is in, right
is out" alone. See PipelineEdge for the smaller filled arrow every carrier edge draws to nest
inside this one.
empty: a carrier output nothing is connected to -- just the ring.

### `CategoryPipelineView.jsx#CHIP_KINDS`

A subject ('linked item: X', 'property: X'), predicate ('= NATURE', a <select> row's own branch
caption), or test ('= APPROVED', 'any match' -- a predicate box's own comparison) chip -- see
textChip in categoryPipelineLayout.js. kind drives which pill style it renders as (see
CategoryPipelineView.css): a filled green rounded rect for a subject, an unfilled light-blue one for
predicate/test alike -- the same content (a leaf predicate's own comparison text) read in two
different places, reached via two different CSS classes only because they're built by two
different layout call sites.

### `CategoryPipelineView.jsx#PredicateBox`

One predicate's own box (see categoryPipelineLayout.placePredicateBox and
pipelineConditionText.describePredicateBox) -- a bordered rect labeled with the predicate's family
('count', 'totality', 'value'), its own subject chip (if any), each child predicate's own box
(recursively -- a CountedPredicate/TotalityPredicate's own sub-predicate(s), nested arbitrarily
deep), then its own test chip (if any) last.

### `CategoryPipelineView.jsx#PseudoStateNode`

START = a plain filled dot (the standard UML initial-pseudostate convention); END = a ring around
a filled dot. Same shape family as a pin, just bigger -- pin < Start < End. Start previously had a
notch bitten out toward its outgoing edge, but a notch is a fixed direction while an edge's actual
angle depends on where the connected block ends up (rank/sibling layout, or a saved position later)
-- the two didn't reliably line up, which read as a stray triangle rather than an opening. Plain
and unambiguous beats a decoration that can't stay aligned with what it's decorating. Its own
"start"/"end" label sits outside the shape, on whichever side carrier flow isn't pointing --
before Start (nothing flows in from further left), after End (nothing flows out further right) --
so it never has to compete with an edge landing on the shape itself.
editable + the three pointer handlers: present only while the diagram is in edit mode (see
CategoryPipelineDiagram), letting Start/End be dragged around like any other node -- PipelineLayout
itself makes no distinction between a pseudostate's position and a carrier block's.

### `CategoryPipelineView.jsx#CarrierBlockNode`

A block is a full-width header band (its "<add>"-style title, divided from the rest by a
full-width rule) over a body band. The body's single output port always gets its own divided strip
on the right, unlabeled -- there's only ever one. The input side is the same, symmetric, on the
left, for a block with exactly one input port (<add>/<set>/<remove>). A block with several
distinct input ports -- just <filter>, carrier "input" plus its "if" gate reference -- gets its
own FilterNode below instead, with each port its own labeled row.
A conditional block (see conditionalPortLayout) splits its input strip: its input over its "if".

### `CategoryPipelineView.jsx#FilterNode`

<filter> is 3 sections: a full-width title band on top, then exactly 2 below it, divided by one
vertical rule -- the lower-left section holds both input ports (carrier "input", then "if") with
their own labels, the lower-right section holds nothing but the single output pin, the same shape
every other carrier block's own right-side strip has. No separate strip carved out around the left
pins themselves -- that would read as a third, empty-looking middle area, which is exactly the
"central area" this shape deliberately has none of. The "if" pin is drawn in the signal domain's
own color, since it's literally where a dashed signal-reference edge lands (see
SignalReferenceEdge).

### `CategoryPipelineView.jsx#SelectNode`

<select>'s own shape: one shared input pin (centered on the whole body, same as any other block --
it broadcasts internally to every row, see Select.java's own doc comment), then a stack of
independently-gated rows sharing one open content area -- no divider between them, the same as the
stacked chips in an ordinary CarrierBlockNode -- each still with its own output pin at its own
row's y even though nothing visually marks where one row ends and the next begins. The last row is
always the synthetic Otherwise branch -- no chips, just the "(Otherwise)" text (see
CategoryPipelineViewModel's blockLabel) -- a plain routing pin, not a category-adding action, so it's
rendered distinctly from a real row's dashed category chips.

### `CategoryPipelineView.jsx#SignalNode`

A top-level Condition/ConditionGroup -- read, not routed, so it gets no left input strip at all
(see signalNodeDimensions' own comment). Two different internal shapes, matching
signalNodeDimensions/signalRowLayout/signalConditionLayout: a ConditionGroup (more than one pin)
is a title over a stacked pin-row per member Condition, each with its own short label; a bare
Condition (always exactly one pin) is a title over its own root predicate box (see describeCondition
and PredicateBox), with one pin centered on the whole body.

### `CategoryPipelineView.jsx#edgePathD`

Every edge is a polyline (see orthogonalPath) that always connects horizontally at both ends --
turned into an SVG path string, M/L straight into and out of each endpoint, with every *interior*
bend (never the first or last point -- those are real pin terminals, not corners) rounded off by
EDGE_CORNER_RADIUS instead of left as a sharp right angle: each straight run is trimmed short by
the corner's own radius on both sides of it, joined by a quadratic curve through the original
corner point. The radius is clamped to half of whichever of that corner's own two segments is
shorter, so a short stub (e.g. a tight detour) never produces a curve bigger than the straight run
it has to fit on -- without that, two adjacent corners on a short segment could overlap. Shared by
both edge kinds below so the two can never draw their own points differently.

### `CategoryPipelineView.jsx#SignalReferenceEdge`

A "pulled" reference from a Condition's own pin to whatever gate reads it -- dashed and yellow
(see CategoryPipelineView.css), distinct from a solid amber carrier-flow edge, since nothing is
actually pushed along it: see rankByLongestPath's own comment on why signal references carry no
Route at all. isDragging: true for the one edge whose own bend handle is actively being dragged
(see CategoryPipelineViewModel's draggingEdgeKey) -- drawn white instead of its own domain color so
it's unambiguous which edge is actually moving under the cursor, even where it crosses close by
another one.

### `CategoryPipelineView.jsx#PipelineEdge`

Carrier-flow edges -- end in their own small filled arrowhead, always pointing +x (every edge
enters horizontally by construction -- see orthogonalPath), sized to nest inside the hollow one
its own carrier input pin draws at the exact same point (see Pin's own shape="arrow"). A signal
edge draws no such arrow (see SignalReferenceEdge) -- it's pulled, not pushed, so there's nothing
here for a "this is the direction it flows" cue to be about. isDragging: see SignalReferenceEdge's
own comment.

### `CategoryPipelineView.jsx#CategoryPipelineDiagram`

Diagram for the item type's one pipeline -- condition/predicate text is the one place this diagram
does surface gate detail (see pipelineConditionText.js), since a Condition has no admin-authored
name of its own the way a category or a block's title does; everywhere else stays the same shape-only
restraint StateMachineDiagramView's own comment describes. `vm` is its view model
(useCategoryPipelineViewModel): read-only on the Access Categories tab; in the editor dialog, editable
in the sense of repositioning nodes and edge bends -- no editing the pipeline's own structure yet.
No name/title shown -- a pipeline has none; it's identified by its item type.

### `CategoryPipelineView.jsx#CategoryPipelineDiagram`
At `const viewBox = view ? `${view.x} ${view.y} ${view.width / view.zoom} ${view.height / view.zoom}` : undefined`

An SVG viewBox is an infinite-canvas window into the diagram's fixed coordinate space: (x, y)
is its top-left corner, (width/zoom, height/zoom) is how much of the diagram it shows. Panning
moves (x, y); zooming shrinks/grows the window. The SVG itself always stays at a fixed 100%/100%
of the container (see the stylesheet) -- nothing about its own size ever changes, only what
portion of the diagram it's looking at.

## CategoryPipelineViewModel.js

### `CategoryPipelineViewModel.js#blockLabel`

title/categoryNames shown on a carrier block's box -- one chip per category, always a single line
(see categoryPipelineLayout's own comment: the block sizes to fit the name, never the other way
around). A pipeline's own carrier blocks only ever reference categories scoped to the same item type
it's bound to (same assumption AccessCategoriesView makes), so resolving names via that item type's
own category list is enough -- no need to search every category in the system.

ctx: { categoryNamesById, pipeline, schema, itemTypeId } -- schema/itemTypeId only matter for
SELECT's own subjectLabel/conditionLabel text (see pipelineConditionText.js); every other block
type only ever needs categoryNamesById, the same as before condition text existed.

### `CategoryPipelineViewModel.js#blockLabel`
At `const group = inlinedConditionGroupFor(pipeline, block.id)`

A <select> whose rows are each gated by one member of a ConditionGroup it wholly owns
(see inlinedConditionGroupFor) shows that group inline -- a "property: X" header plus each
row's own branch caption (e.g. "NATURE") -- rather than as a separate standalone signal
node purely referenced back in via dashed lines to the very rows that already say the same
thing.

### `CategoryPipelineViewModel.js#signalNodeLabel`

A standalone signal node's own text -- a ConditionGroup's shared subject plus each member's own
short label (same shape blockLabel's SELECT case builds for an *inlined* group, since the content
is the same either way, just drawn in a different place), or a bare Condition's full description
(see describeCondition -- stacked lines, or a nested "count" sub-box for a COUNTED predicate).
testPill(signal, condition, context) / groupBox(group, context): a condition's test as a pill, a
group of tests as a box (see the view model's).

### `CategoryPipelineViewModel.js#useCategoryPipelineViewModel`
At `const [view, setView] = useState(initialView ?? null)`

Pan/zoom -- an infinite canvas (viewBox window into the diagram's own coordinate space), not
native container scrolling. useStateMachineDiagramViewModel's own pan (scrollLeft/scrollTop
under a bigger-than-container SVG) only ever has somewhere to go once zoomed in past 1:1, which
is fine there since that diagram always starts at a plain 1x. This one starts zoomed to *fit* the
display area instead (so it fills the space from the moment it renders, same as before pan/zoom
existed at all), meaning right at that starting point there's typically no overflow for native
scrolling to pan through -- panning would silently do nothing exactly where someone would first
try it. A viewBox window has no such constraint: pan.x/pan.y can move freely in any direction at
any zoom, the same "grab the canvas" feel as the legacy admin UI's BPMN/DMN process editor.

view: { x, y, zoom, width, height } -- (x, y) is the diagram-space point shown at the
container's top-left corner; zoom is container-pixels-per-diagram-unit; width/height are the
container's own CSS pixel size as of the last measurement, carried in state (rather than read
from the ref during render, which React refs don't support -- a ref mutation alone never
triggers a re-render) so the View can build a viewBox from plain state with no ref access of its
own. Seeded from initialView (the caller's own remembered pan/zoom for this item type, if any --
see AccessCategoriesView's viewByItemTypeIdRef) rather than always starting null, so switching back
to a pipeline already visited this session resumes exactly where it was left; the fit-zoom effect
below only ever computes a fresh fit when there's truly nothing to resume. Still null on a first
visit, so the very first layout effect can set the real fit view before the browser ever paints a
frame, rather than visibly snapping from some placeholder to the fit view.

### `CategoryPipelineViewModel.js#useCategoryPipelineViewModel`
At `const x = layout.minX + layout.width / 2 - el.clientWidth / 2 / clampedZoom`

Centers the diagram within the container, the same centering preserveAspectRatio="xMidYMid
meet" used to give for free -- the container is usually a little wider or taller than the
diagram's own aspect ratio, so one axis has slack to split evenly on both sides. Anchored at
layout.minX/minY, not (0, 0) -- content doesn't necessarily start there (an admin-dragged
position can put a node, or Start's own label overhang, left of or above wherever the
fallback layout ever would -- see computeLayout's own comment on minX).

### `CategoryPipelineViewModel.js#useCategoryPipelineViewModel`
At `useEffect(() => {`

Wheel: plain scroll pans (including a trackpad's two-finger gesture, which the browser reports
as deltaX/deltaY on a wheel event), Ctrl/Cmd+wheel zooms (also how a trackpad pinch is reported)
anchored so whatever diagram point was under the cursor stays under it. Wired as a native
listener (not a React onWheel prop) because React's synthetic wheel handler is passive by
default -- calling preventDefault() inside it is silently ignored, which would leave the
browser's own page-scroll/zoom fighting this one.

## SubjectPicker.jsx

### `SubjectPicker.jsx#SubjectPicker`

What a condition reads, as a chain from the pipeline's own item type: one dropdown per thing the subject passes
through, each choosing its next step. On an item: that item ("the Cover"), one of its properties, an item it's
linked to (which adds a row for that item's type), its link itself (which adds a row for the link), or its state
in one of its state machines. On a link: the link itself, one of its own properties, or the item at its far end.
Offers only what the evaluator can read: no object-typed properties (nothing steps into them yet), no links to
traits; and, outside a counting condition, only links to at most one item (a plain condition reads one value). A
counting condition steps through a link to several items, or onto several links, once for each.

subject: a Context, or null for the item itself. counting: it's a counting condition's subject. name: its label
("Subject", or "Reads" for a test's own). itselfAllowed: whether the starting item (or link) is a choice -- not
for what a test reads, which is something of it. start: what the chain starts on, { kind: 'item', itemTypeId }
or { kind: 'link', link } (see linksOf) -- the pipeline's item type (itemTypeId) unless given.

## TestPicker.jsx

### `TestPicker.jsx#TestPicker`

A condition's test: which one (only those its subject can have -- see pipelineTests.testsFor),
the operator when the test leaves it open (a list's "sum"), and its value(s), shaped by what the
value is. A test that doesn't fit the subject reads as "Choose a test".

end: what the subject ends on (pipelineTests.subjectEnd). onChange(predicate, key): key groups a
field's typing into one undo step.

## categoryPipelineLayout.js

### `categoryPipelineLayout.js#PSEUDO_DIAMETER`

Pure layout math for a category decision pipeline diagram -- a pipeline (+ its own saved
PipelineLayout.positions, if any, + each carrier block's category names, + each signal block's own
condition text) in, concrete node rects and edge point-lists out. No React, no DOM, no mutable
state -- same separation StateMachineDiagramView keeps from stateMachineLayout, though this module
is deliberately its own (not a shared import from stateMachineLayout.js) -- the two diagrams are
different things (see the design discussion this was built from) and shouldn't be coupled just
because a couple of small text helpers happen to overlap.

Deliberately NOT an auto-layout engine the way stateMachineLayout.js is. Layout here is
admin-authored and persisted (see org.ntrloc.graph.access.PipelineLayout's own comment: the editor
owns correctness, the server never recomputes it) -- this module only ever uses a saved position
verbatim when one exists. The rank-based placement below is strictly a "nothing saved yet"
fallback for a pipeline with an empty layout, not a general layout algorithm competing with the
editor; once the editor exists and an admin drags a node, that saved position is what renders from
then on, not this.

Schema-free, deliberately: condition/category *text* is always resolved by the caller
(CategoryPipelineViewModel, which has schema access -- see pipelineConditionText.js) and handed in
already-shaped (blocks/signalDescriptions below); this module only ever turns already-resolved
strings into pixel geometry, never an id into a name itself.

### `categoryPipelineLayout.js#TITLE_AREA_HEIGHT`

Vertical geometry of a carrier block, shared between this module's height calculation and the
View's rendering -- same reasoning as STRIP_WIDTH above, one set of numbers instead of two places
agreeing by coincidence. A block is two horizontal bands: a full-width header (the "<add>"-style
title, its own row, divided from the rest by a full-width rule) and a body band below it (where
the port side-strips/pins and category chips live -- see chipLayout and CarrierBlockNode). Pins
attach to the body band's own vertical center, not the whole block's, since the header isn't part
of the carrier-flow path.

### `categoryPipelineLayout.js#HEADER_ICON_SIZE`

Every carrier block and signal node's own edit (left) and delete (right) icons, shown in its
header's own corners only while editing (see headerIcons below) -- but reserved in its own width
unconditionally (see bodyWidth/selectBodyWidth/filterNodeDimensions/signalNodeDimensions), whether
or not the diagram is currently in edit mode, so a node never resizes just because editing was
toggled. The title stays centered on the node's own *full* width regardless of the icons (see
chipLayout) -- never narrowed to center over just the space between them -- so a node whose width
the title alone drives (titleCandidateWidth) needs *two* of HEADER_ICON_SIDE_RESERVE, not one:
clearing one icon (plus HEADER_LABEL_ICON_GAP's own minimum breathing room) on each side while
staying centered means each side's own reserve has to hold regardless of which side's icon is
actually closer. <filter> in particular has no other content driving its width wider than its own
ports need (see filterNodeDimensions' own comment) -- it's the one block type a title's own
requirement most often actually decides.

### `categoryPipelineLayout.js#BOX_CONTENT_GAP`

The vertical rhythm inside a predicate box specifically (see predicateBoxHeight/placePredicateBox):
label to its own context chip, context chip to whatever follows (a sub-predicate's own box, or this
box's own test chip when it has no children), and the last sub-predicate to this box's own test
chip. Deliberately its own constant, not TEXT_CHIP_GAP -- a predicate box's stacked pieces read as
distinct statements ("what's being read" / "what's nested under it" / "what the whole thing
resolves to"), not just a list of chips, so it gets a wider, independently-tunable gap.

### `categoryPipelineLayout.js#PSEUDO_LABEL_GAP`

Start/End each carry a "start"/"end" text label just outside their own shape (see
CategoryPipelineView.jsx's PseudoStateNode) -- outside their own rect entirely, so it's not covered
by nodeDimensions/rects the way everything else is. The canvas's own bounding box (and the
fallback layout's own rank0 starting x) reserves room for it explicitly here, or it renders
clipped past the diagram's own left/right edge. Exported so the View positions its label at
exactly this same gap, not a second number that happens to match.

### `categoryPipelineLayout.js#PSEUDO_INPUT_ARROW_GAP`

How far short of End's own circle an edge's input point lands -- not the line itself, but far
enough that the edge's own terminal arrowhead (see CategoryPipelineView.jsx's EDGE_ARROW_HALF_WIDTH/
EDGE_ARROW_OFFSET_X) lands with its tip exactly on the circle's own boundary, not short of it (a
visible gap) or past it (buried in the circle). Landing the line's own target exactly on the
boundary would do the burying -- the arrow is centered on its own terminal point, so half its own
width would land inside the circle -- hence this gap, sized to cancel exactly that: EDGE_ARROW_HALF_WIDTH
(how far the tip extends ahead of the terminal point) minus EDGE_ARROW_OFFSET_X (the terminal
point's own leftward nudge off center).

### `categoryPipelineLayout.js#textChip`

A subject ('linked item: X', 'property: X'), predicate ('= NATURE', a <select> row's own branch
caption), or test ('= APPROVED', 'any match' -- a predicate box's own comparison, see
placePredicateBox) chip -- the colored-pill shapes the design calls for (filled green for a
subject, unfilled light-blue for predicate/test alike -- see CategoryPipelineView.css), auto-sized to
its own text rather than stretched to fill a shared strip the way a category chip is (see chipLayout).
x is the chip's own left edge; a centered caller passes centerX - width/2 instead.

### `categoryPipelineLayout.js#headerIcons`

Where a node's delete icon lands: its header's STANDARD_PADDING-inset right corner, vertically
centered in the header band. null when not editable. Both header corners stay reserved
(HEADER_ICON_SIDE_RESERVE each), so the centered title keeps clear of the icon. Shared by
chipLayout/filterPortLayout/selectRowLayout/signalRowLayout/signalConditionLayout so every block
and node places it the same way.

### `categoryPipelineLayout.js#titleCandidateWidth`

categoryNames: this block's own category names, already resolved from ids (see
CategoryPipelineViewModel's blockLabel). Body width is the wider of two independent requirements:
the category chips' own (ordinary BODY_SIDE_MARGIN-padded) width, or the title's own -- and the
title's is 2 * (HEADER_ICON_SIDE_RESERVE + HEADER_LABEL_ICON_GAP), not one, because the title
centers on the block's full width (see chipLayout), not just the space between the icons: clearing
each side's own icon (plus HEADER_LABEL_ICON_GAP's own minimum breathing room) while staying
centered means both sides need the same reserve, regardless of which one actually binds (see
HEADER_ICON_SIDE_RESERVE's own comment, and titleCandidateWidth, shared with selectBodyWidth/
filterNodeDimensions/signalNodeDimensions so the four block/node shapes can't disagree on what
"enough room" means).

### `categoryPipelineLayout.js#rowContentHeight`

A row's own content height: stacked category chips, same formula as the ordinary chips-under-title
case. The "(Otherwise)" row (see blockLabel) has no chips of its own -- just its own text line. An
optional condition-branch caption (see blockLabel's SELECT case -- set only when this row's gate
traces back to one member of a ConditionGroup this <select> wholly owns) sits inline, beside the
row's own first category chip rather than stacked above it (see selectRowLayout) -- it only ever
adds width, never height.

### `categoryPipelineLayout.js#predicateColumnWidth`

<select> is the one carrier block whose body isn't "title + stacked chips over a single shared
output pin" -- it's a stack of independently-gated rows (see Select's own doc comment), each
needing its own output pin at its own row's y. blockLabel represents that as label.rows: one entry
per select.adds[i], plus a synthetic trailing row (otherwise: true) whose id is the Select block's
own id -- unifying "the block's own output pin" and "a row's output pin" into one list, since
that's exactly what the Otherwise pin is: a row with no chips of its own. subjectLabel (optional):
subject pill (e.g. "property: owner") header for a ConditionGroup this <select> wholly owns and therefore renders inline
rather than as its own standalone signal node -- see inlinedConditionGroupFor. See selectRowLayout,
which lays these rows out the same way chipLayout lays out an ordinary block's chips.
A row's own required width: its condition-branch caption (see rowContentHeight's own comment),
then CRITERIA_RIGHT_MARGIN, then the widest of its own category chips -- all three sit on one line,
which is what tends to make a <select> with inlined branch captions wider than most other blocks.
The one shared width every row's own condition chip (if it has one) reserves -- like a table
column's width, driven by its widest cell, not each row's own -- so every row's category chip(s)
start at the same x regardless of how long *that* row's own branch caption happens to be. Shared
by selectBodyWidth (sizing the block) and selectRowLayout (actually placing the chips) so the two
can't drift apart. 0 when no row has one at all (an ordinary <select>, no inlined ConditionGroup).

### `categoryPipelineLayout.js#filterNodeDimensions`

<filter> has two distinct left-side input ports -- its carrier "input" and its "if" gate
reference -- rather than the single shared strip every other carrier block gets (see
filterPortLayout and CarrierBlockNode's own comment on why that split exists). Both still fit the
same row-stacking rhythm as everything else (ROW_MIN_HEIGHT each), just two of them instead of a
single bodyMidY-centered pin.
Sized tightly to its own two ports, not padded out to MIN_BODY_WIDTH the way every other block
is -- a <filter> has nothing else to grow for (no title-adjacent content, no category chips), so
that floor would only ever add dead space. Left section: STRIP_WIDTH (the pin, already with its
own 10px margin on each side -- see filterPortLayout's own x) plus the wider of "input"/"if"
plus one trailing STANDARD_PADDING past it, sharing STRIP_WIDTH's own right margin as the gap
before the label rather than stacking a second gap on top of it. Right section: STRIP_WIDTH again,
for the output pin alone.

### `categoryPipelineLayout.js#signalNodeId`

The signal domain: a top-level Condition/ConditionGroup is read, not routed -- it has no carrier
input/output of its own, just one addressable pin per Condition it contains (a bare Condition is
one pin; a ConditionGroup is several, one per member condition -- see Pipeline's own doc comment
on topLevelSignals). A ConditionGroup has no id of its own to key a node/position by (only its
member Conditions are individually addressable -- see ConditionGroup.java), so it's keyed by its
first condition's id instead.

### `categoryPipelineLayout.js#inlinedConditionGroupOwner`

A ConditionGroup renders inline inside the one <select> whose tests it is (see blockLabel's SELECT
case), rather than as its own standalone pulled-from node -- a <select> already shows each member's
own branch as a row. Only applies when every reference to the group's pins, anywhere in the
pipeline, is one of that <select>'s rows; a group read anywhere else -- a <select>'s own "if"
included -- or a bare Condition still gets its own standalone node.

### `categoryPipelineLayout.js#predicateBoxMinWidth`

A predicate box's own minimum content width (see pipelineConditionText.describePredicateBox for the
{label, subjectText, testText, children} shape), bottom-up: the widest of its own subject/test chip
and its own children's boxes, each of which needs BODY_SIDE_MARGIN clear on every side of ITS
widest content just like this box does around its own (a child is itself a bordered box, not bare
content) -- it isn't enough to reserve only a child's own inner width, or that child's box ends up
exactly BODY_SIDE_MARGIN too narrow to actually contain itself.

### `categoryPipelineLayout.js#predicateBoxHeight`

A predicate box's own height, bottom-up: its header, an optional subject chip, each child's own box
stacked top to bottom, then an optional test chip for its own test -- last, since a compound
predicate's own test (e.g. CountedPredicate's count quantifier) describes the *result* of
everything above it, not a detail of any one child (see CategoryPipelineView.css's own comment).
BOX_CONTENT_GAP separates consecutive pieces only (never trails after the last one) -- the box's
own bottom padding is ROW_PADDING_Y alone, the same way every other block in this module reserves
exactly one bottom padding, not a padding plus a leftover inter-piece gap.

### `categoryPipelineLayout.js#signalNodeDimensions`

description: this node's own {subjectLabel, rowLabels} (a ConditionGroup) or {subjectLabel, test |
box} (a bare Condition: its subject's pill, and its test -- a pill, {lead, text}, or for a counting or
all/any/none test a root box, see pipelineConditionText.describeCondition) from
CategoryPipelineViewModel. No predicate detail at all when absent (schema still loading, or a shape
this module doesn't know how to size yet) -- still a valid, if minimal, box. Only a right-side
strip: unlike a carrier block, a signal block has no input of its own to feed, so there's nothing on
the left to reserve room for.
titleCandidateWidth (see its own comment) competes against the node's own content width in both
branches below, same as bodyWidth/selectBodyWidth/filterNodeDimensions -- the title's own
requirement is never just folded in as one more candidate alongside the content, nor added
unconditionally on top of it, since the two need different margins (2 * (HEADER_ICON_SIDE_RESERVE
+ HEADER_LABEL_ICON_GAP) vs. 2 * BODY_SIDE_MARGIN) and only the wider actually has to win.

### `categoryPipelineLayout.js#signalRowLayout`

A standalone ConditionGroup's own stacked pin-rows -- same shape as before text existed (one row
per member Condition, each with its own output pin), now also carrying that member's own short
label (see pipelineConditionText.describeTestPill) and an optional subject pill (e.g. "property: owner") header for
the group's own shared subject. Rare in practice -- our one real pipeline's only ConditionGroup is
inlined into its <select> (see inlinedConditionGroupOwner) -- but kept correct for a group that
ever is referenced from more than one place.
editable: see headerIcons -- only governs whether the icons themselves are drawn, never this
node's own size or where anything centers (both are now constant regardless of edit state -- see
bodyWidth's own comment). centerX is full-width throughout, including the title (see chipLayout's
own comment on why that can never overlap the icons, via titleCandidateWidth in
signalNodeDimensions).
otherwiseId: the group's otherwise pin, the last of pinIds, drawn as an "(Otherwise)" row.

### `categoryPipelineLayout.js#signalRowLayout`
At `const centerX = rect.x + rect.width / 2`

Centered on the whole box, not just its body left of the output strip -- a signal node has a
strip on its right only (no left input strip to balance it, unlike a carrier block's own
symmetric two-strip body), so centering within the body alone would read as off-center against
the box an admin actually sees (see CarrierBlockNode/chipLayout for the symmetric case this
otherwise matches).

### `categoryPipelineLayout.js#placePredicateBox`

Top-down: places one predicate box at (x, y), stretched to `width` -- already decided by the
outermost caller (signalConditionLayout, from the signal node's own established rect, which
signalNodeDimensions sized off this same box's own predicateBoxMinWidth) -- so every nested level
reads as a uniform-width frame inset from its parent by BODY_SIDE_MARGIN, not sized to its own
narrower content. Order matches the mockup this was built from: subject chip (what's being read),
then each child box (what's being tested on it), then this box's own test chip last (what the whole
box resolves to -- see predicateBoxHeight's own comment on why the test comes after the children).
BOX_CONTENT_GAP is only ever added *before* a piece that has a piece above it (mirroring
predicateBoxHeight's own pieceCount - 1 rule), never trailing after the last one. The test chip is
horizontally centered on the box's own width, unlike the subject chip and every nested child box
(both left-inset by BODY_SIDE_MARGIN) -- a box's own test is its single, standalone verdict, not
one more line of stacked content reading left-to-right with the rest.

### `categoryPipelineLayout.js#conditionContentHeight`

A standalone bare Condition's own content: one recursive predicate box (see placePredicateBox),
rooted at headerBottom + CONTENT_TOP_GAP and stretched to the body's own available width (the same
width signalNodeDimensions already reserved for it via predicateBoxMinWidth, so the two can't drift
apart). Exactly one output pin, centered on the whole body the same way an ordinary carrier block's
single pin is (see bodyMidY) -- a bare Condition is always exactly one addressable pin (see
signalPinIds).
editable: see headerIcons -- only governs whether the icons are drawn. The predicate box below the
title sits well clear of the icons' own band regardless (same reasoning as chipLayout's own
comment), so its own width is untouched by titleCandidateWidth -- only signalNodeDimensions' own
sizing needs to know about it, not where this box is actually placed.
A bare condition's body content, top to bottom: its subject's pill, then its test's pill or box.

### `categoryPipelineLayout.js#orthogonalPath`

An edge always connects horizontally at both ends -- an output pin's own line always leaves it
heading right, an input pin's own line always arrives heading right too (approaching from its own
left side), no matter where the other end actually sits. When the target is comfortably to the
right, that's a single two-bend "S" path straight across, with exactly one adjustable bend: the
vertical run's own x. When it's at or behind the source -- the common case for a signal edge,
since the signal column sits to the right of whatever it's gating -- the path can't just zigzag:
it has to leave the source, double back below both ends, and come into the target from its own
left side the same as any other edge does, with exactly one adjustable bend: the detour lane's
own y. `bend` is that one saved override (a plain number, from PipelineLayout.edgeBends -- see
CategoryPipelineViewModel), undefined for an edge the admin never touched, in which case this picks
the same default it always has. No collision avoidance either way -- this stays a deliberately
cheap router, not the rank-distance one stateMachineLayout.js needed; an admin drags the one bend
each shape actually has, not an arbitrary polyline.

Returns both the drawable `points` and the single draggable `handle` for that one bend -- its own
position, and which axis dragging it is allowed to move along -- so the View never has to
re-derive either from the path shape itself.

### `categoryPipelineLayout.js#rankByLongestPath`
At `const rowIdsBySelectId = new Map(`

A <select> row has no Route pointing to it from outside -- it's fed internally by the block's own
input, not addressed by any route's own inputPinIds (see Select's own doc comment) -- so without
this, a row's id never gets enqueued at all, and anything the row itself feeds (e.g. a downstream
<filter>) never gets ranked either, silently falling back to rank 0: the same column as Start.
Seeded at the *same* rank as the owning Select, not rank+1, since a row is logically part of the
Select's own slot (its own output pin lives at the Select's own column too), not a further
downstream step.

### `categoryPipelineLayout.js#computeLayout`

positions: Map<UUID, {x, y}> decoded from the pipeline's own PipelineLayout.positions (empty map
if nothing saved yet, never null). blocks: Map<UUID, {title, categoryNames}> from
CategoryPipelineViewModel -- see nodeDimensions' own comment on why sizing needs this.
signalDescriptions: Map<signal node id, {subjectLabel, rowLabels} | {lines, nested}> from the same
place -- see signalNodeDimensions. edgeBends: Map<edge key, number> decoded from
PipelineLayout.edgeBends (empty map if nothing saved yet, never null) -- see orthogonalPath.
No `editable` param -- every node's own size always reserves room for its edit/delete icons (see
HEADER_ICON_SIDE_RESERVE), whether or not the diagram is currently in edit mode, so a block never
resizes just because editing was toggled. Edit mode only ever affects whether the icons themselves
are drawn (see headerIcons), decided where each node's own layout is actually placed (the View's
own chipLayout/filterPortLayout/selectRowLayout/signalRowLayout/signalConditionLayout calls), not
here.

### `categoryPipelineLayout.js#layoutCarrierNodes`

minX/minY track the tightest bounding box actually needed, the same way maxX/maxY always have --
not just assumed to be 0. That assumption held while only the fallback layout existed (rank0
always starts at PADDING, never negative), but an admin's own saved position can put a node
anywhere, including left of or above where the fallback ever would -- and Start's own "start"
label (see START_LABEL_OVERHANG) extends further left still, well past Start's own rect, exactly
the same way End's "end" label extends right past its own rect (see maxX below). Without
tracking this properly, the View's own fit-zoom -- which centers the viewport over exactly this
box -- has no way to know content starts before 0, and clips whatever does.

### `categoryPipelineLayout.js#outputPoint`

A pseudostate's attach point is its own center (a circle has no header/body split). An ordinary
carrier block's is its output/input pin center: STRIP_WIDTH/2 inset from that side's edge,
vertically centered in the body band below the header (see bodyMidY), exactly where
CarrierBlockNode draws the pin itself. The shared input pin uses this same formula even for a
<select> block -- there's exactly one input, centered on the whole body, that broadcasts
internally to every row (see Select's own doc comment).

### `categoryPipelineLayout.js#inputPoint`

A pseudostate's input point lands on its own left edge, not its center -- unlike its own output
point (still dead center, since nothing ever targets Start and an edge leaving End doesn't
exist), this one is a real edge's own target, and landing it at the circle's exact center used
to bury the edge's own terminal arrowhead inside End's own filled dot instead of leaving it
visible just before the shape it's entering, the same way any other carrier input pin's arrow
already sits at its own block's own left edge rather than somewhere inside the block.

### `categoryPipelineLayout.js#computePinPositions`

outputPinPositions has one entry per *pin*, not per node -- an ordinary block contributes one
(keyed by its own id), a <select> block contributes one per row (keyed by each row's own id,
including the synthetic Otherwise row keyed by the Select's own id -- see nodeDimensions' own
comment on label.rows), and a signal block contributes one per Condition it contains (see
signalNodes above). inputPinPositions stays one-per-node: nothing ever routes to a select row
from outside (it's fed internally), so a route's target is always an ordinary node id or a
Select's own id, never a row id.

gateAnchors is the pull-edge counterpart: one point per *gate owner* (a conditional block's "if",
or -- inside a <select> -- a specific row's own id, since each row carries its own gate; Otherwise
has none) to land a reference edge on. Always on the body's own left edge, the same side (and for a
<select> row, the same y) its carrier input already enters from -- a reference edge connects
horizontally at both ends the same as a carrier one does (see orthogonalPath), which a
top-of-block or top-of-row point never could.

### `categoryPipelineLayout.js#computeSignalEdges`

Signal (pull) edges: dashed, drawn straight from everywhere a Condition's own pin is read, not
from a Route -- a gate is consulted, never fed (see rankByLongestPath's own comment). Walks the
raw carrierBlocks rather than `blocks`/labels, since gate data is already right there and this
needs no category-name resolution at all. A pin belonging to an inlined ConditionGroup (see
inlinedConditionGroupOwner) has no entry in outputPinPositions at all -- it's shown inline inside
its owning <select> instead -- so it's silently skipped here rather than drawing a dashed line to
nowhere.

### `categoryPipelineLayout.js#chipLayout`

Body-relative geometry the View needs to place the title and each stacked chip inside a carrier
block's rect -- kept here so the pixel math backing "does this fit" (nodeDimensions, above) and
"where exactly do I draw it" (the View) can't drift apart. categoryNames: this block's own category
names (plain strings, already resolved from ids). editable: see headerIcons -- governs only
whether the icons are drawn; the *title* centers on the body's own full width regardless (see
titleCandidateWidth -- the block is always wide enough that this can never overlap the icons,
rather than the title narrowing its own centering to dodge them), same as the chips below it,
which sit below the header band the icons live in and so never had to dodge them either.

### `categoryPipelineLayout.js#filterPortLayout`

<filter>'s own port geometry: two stacked left-side pins (carrier "input", then "if") instead of
the single shared strip every other carrier block gets -- see filterNodeDimensions. The "if" port
doubles as the gate anchor a dashed signal-reference edge lands on (see computeLayout), landing
precisely on the labeled port it actually belongs to instead of the block's top-center the way an
ordinary gated block's does.

### `categoryPipelineLayout.js#selectRowLayout`

chipLayout's counterpart for a <select> block: rows.map, not categoryNames.map, since each row needs
its own top/height/midY (for its own divider and its own output pin) in addition to its own
chips -- see nodeDimensions' own comment on label.rows and rowHeight above, which this mirrors
exactly so a row's reserved space and its actual drawn position never drift apart. subjectLabel
(optional): the subject pill (e.g. "property: owner") header for a ConditionGroup this <select> wholly owns (see
inlinedConditionGroupFor) -- pushes every row down to make room, same as a signal node's own
property-label header (see signalRowLayout).
editable: see headerIcons -- governs only whether the icons are drawn. centerX is full-width
throughout, including the title (see chipLayout's own comment on why that can never overlap the
icons, via titleCandidateWidth in selectBodyWidth).

## pipelineConditionText.js

### `pipelineConditionText.js`

Turns a Condition/ConditionGroup's own subject chain + predicate tree into the short, readable
text the diagram shows inside a signal block -- the one place in this diagram that *does* surface
gate/condition detail, deliberately, since a Condition has no admin-authored name of its own the
way a category or a block's title does; this is the only way to say what it actually reads. Schema-
aware (needs property/link/state-machine names by id, crossing item-type boundaries as a subject
chain follows a link to another type), so this lives here rather than in categoryPipelineLayout.js,
which stays deliberately schema-free pure math.

Pragmatic, not exhaustive: every predicate type gets *some* text (falls back to a humanized type
name), but only the shapes this pipeline actually uses (STRING_EQUALS/STRING_LIST_INCLUDES/NUMBER/
STATE_EQUALS/EXISTS, COUNTED, TOTALITY) get real phrasing. `schema` is the raw admin schema
snapshot from useSchemaSnapshot() -- the one place this diagram reaches past the shaped per-concept
Models (ItemTypeModel/LinkModel/StateMachineModel), which are each scoped to a single item type and
can't resolve an id against whatever type a chain has stepped onto by then.

### `pipelineConditionText.js#describeConditionSubject`

Walks a Context chain (Self | StepToProperty | StepToItem | StepToLink | StepToStateMachine) into a dotted path
of human names plus what kind of thing it ends on -- a property, a state machine (StepToStateMachine
is always a terminal step, never carries its own `next`), a link (a StepToLink with nothing after it), or nothing
at all (bare Self). StepToItem follows a link onto another item type, changing whose properties and state
machines everything past it resolves against; StepToLink stands on the link itself, whose own properties a
StepToProperty then reads and a StepToItem goes through to its far item.
onLink: the link (see linksOf) the chain starts standing on -- a test within a count over links.

### `pipelineConditionText.js#describePredicateBox`

Every predicate -- leaf or compound, at any depth -- renders as its own bordered box, labeled with
a fixed, predicate-family label rather than its exact type: 'count' for a CountedPredicate,
'totality' for a TotalityPredicate, 'value' for every leaf comparison type alike (there are ~30 of
those -- STRING_EQUALS, NUMBER, STATE_EQUALS, etc. -- and spelling out which one it is would be
noise; "value" already says "this is a comparison", which is all an admin needs to read it). A
box's own `testText` is its own associated comparison/quantifier phrase, when it has one directly --
every leaf does; CountedPredicate's is its own countPredicate (describeCountQuantifier); TOTALITY's
is its own ALL/ANY/NONE qualifier -- shown inside this box, never a child's. `children` is this
predicate's own nested sub-predicate(s) (TOTALITY's subPredicates, CountedPredicate's single
subPredicate), each its own recursively described box -- CountedPredicate.java's own doc comment
allows subPredicate to itself be another CountedPredicate or a TotalityPredicate, nested arbitrarily
deep, so this recurses rather than assuming a child is always a leaf.
onLink: the link a test within a count over links stands on (see describeConditionSubject).

### `pipelineConditionText.js#describeCondition`

The full, standalone rendering of one Condition -- always one recursive predicate box (see
describePredicateBox), rooted either at the Condition's own leaf predicate (a 'value' box, carrying
a subject chip only if its chain actually traverses something beyond bare Self) or, for a COUNTED/
TOTALITY predicate, at that compound predicate's own box.
A condition's own subject, when it's anything but the item itself (nothing to show for that), shows
even before it has a test.
withSubject false: leave the subject out of the text (it's shown on its own, as a pill).

## pipelineDraft.js

### `pipelineDraft.js#refitTest`

keeps(predicate): whether a test still fits the new subject -- one that doesn't is cleared. A test
reading a subject of its own doesn't read this one, so stays as it is.
Each test, given the condition's new subject: one reading a subject of its own (Reads) only stays
under the item itself; any other only while it still fits (keeps). A test that doesn't is emptied,
a group of tests keeping its shape.

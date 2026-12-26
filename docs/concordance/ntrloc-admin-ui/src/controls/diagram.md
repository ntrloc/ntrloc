# ntrloc-admin-ui/src/controls/diagram

Comments moved out of this directory's code: the originals of what was cut or reworded there, and pointers into the
design documents. See [the concordance README](../../../README.md).

## DiagramCanvas.jsx

### `DiagramCanvas.jsx#DiagramCanvas`

The surface a diagram is drawn on: an SVG showing the part of the diagram `canvas` (from
useDiagramView) says, in diagram units. A read-only canvas sizes its own height to the diagram;
an interactive one fills its container. `overlay` is plain HTML over the canvas that doesn't
move or scale with it. onBackgroundPress fires on a press on the canvas itself, not on anything
drawn on it that handles its own presses -- e.g. to clear a selection.

## DiagramEdge.jsx

### `DiagramEdge.jsx#DiagramEdge`

One routed edge (from routeEdges): its line, an arrowhead, and an optional label on its middle
segment.

Given onSegmentPointerDown(event, segment), each segment (and the label, for its segment) can be
grabbed to drag it sideways; given onEndPointerDown(event, 'from' | 'to'), its ends can be dragged
round their boxes. `selected` draws it highlighted, with a grip on each segment and a handle on
each end -- and, given onDelete, a delete button under its label.

## DiagramPalette.jsx

### `DiagramPalette.jsx#DiagramPalette`

A diagram editor's palette, on the left of the diagram: a strip of categories, each opening a
flyout of the things it adds when it's hovered (or clicked). An item is dragged onto the canvas, or clicked and then placed with a
click on the canvas (Escape, or a click anywhere else, puts it down again).

categories: [{ id, label, icon, items: [{ id, label, icon, description }] }], icons being small SVG
elements. Hovering an item with a description shows it in a card beside the flyout.
targetRef: the canvas element items are placed on. onPlace(item, { clientX, clientY }): where one
was placed.

## orthogonalRoutes.js

### `orthogonalRoutes.js#STUB`

Manhattan routing between boxes: every line is a run of horizontal and vertical segments, leaving
and entering its boxes square to a side. Pure geometry -- rects in, point lists out.

A line's layout is { from, to, values }:
- from / to: where it attaches -- { side, at }, `at` being how far along that side (0 to 1, left to
  right or top to bottom).
- values: where each of its middle segments lies -- an x for a vertical one, a y for a horizontal
  one, in order from the start. Segments alternate, so one number places each. A line between two
  left/right sides (or two top/bottom ones) has an odd number of middle segments; between a
  left/right side and a top/bottom one, an even number.
Any of the three can be missing, and gets a default: facing sides of the two boxes, spread along
the side where several lines meet it, and the fewest segments that leave and enter each box
cleanly. Moving a box keeps its lines' layouts, so only their first and last segments stretch.

## startDiagramDrag.js

### `startDiagramDrag.js#startDiagramDrag`

Starts a drag from a pointerdown: onMove gets the distance moved so far in diagram units (screen
pixels over `zoom`), onEnd fires on release, told whether it moved at all. Listens on the window, so
the drag carries on outside whatever was grabbed. Stops the event, so a drag on a box doesn't also
pan the canvas under it.

threshold: screen pixels the pointer has to move before it's a drag -- before then onMove isn't
called, so a press that barely moves is a click (onEnd(false)).

## useDiagramView.js

### `useDiagramView.js#useDiagramView`

Which part of a diagram a DiagramCanvas shows. `bounds` ({ minX, minY, width, height }, in diagram
units) is everything drawn.

interactive: the canvas pans (drag the background, or scroll) and zooms (ctrl/cmd + scroll),
starting fitted to the bounds. Otherwise it always shows the whole diagram, never larger than life,
and doesn't take the wheel -- so a page of them still scrolls -- and `height` is the height that
fits the diagram at the canvas's width.

# ntrloc-admin-ui/src/controls/collapsible-panel

Comments moved out of this directory's code: the originals of what was cut or reworded there, and pointers into the
design documents. See [the concordance README](../../../README.md).

## CollapsiblePanel.css

### `CollapsiblePanel.css`

 Always absolutely positioned within collapsible-panel, even when not floating, so that
collapsed -> floating only ever changes this inner panel's own width -- never the space
collapsible-panel reserves in its container's layout. Floating is an overlay on top of
content, not a reflow of it.

Width is its own literal custom-property reference, not a percentage of collapsible-panel's
current width -- a percentage would recompute against the parent's own in-flight transition
value (e.g. falling back to the collapsed width the instant floating turns off mid-lock-
animation, before the parent has finished growing back), producing a visible shrink-then-expand
double-motion. Both elements transitioning from their own current rendered value to the same
target keeps them in lockstep.

### `CollapsiblePanel.css`

 Collapsed-and-not-floating's rail is narrower than most titles -- without this, the title and
toggle button compete for the same cramped header row and the button (flex's second child,
pushed to the far side by justify-content: space-between) ends up clipped out of view entirely
by the panel's own overflow: hidden, leaving the toggle unreachable. Hiding the title there
keeps the toggle the one thing the rail always guarantees room for.

## CollapsiblePanel.jsx

### `CollapsiblePanel.jsx#CollapsiblePanel`

A panel that's either locked open (full width, pushes sibling content), collapsed (a narrow
rail), or floating (collapsed's rail hovered -- temporarily overlays back open without
reflowing anything else) -- see useCollapsiblePanel for the state machine itself. Controlled,
like every other control here (locked/floating/the handlers all owned by the caller via that
hook) -- this component only ever renders what it's told.

side: 'left' (the default) or 'right' -- which edge of its container it sits on, so which way it
collapses and its chevron points.

title is optional: the nav Sidebar renders no header text of its own (just the toggle, with its
nav links as the body), while e.g. a category list panel names itself. Either way the toggle
button sits in the same header row, pushed to the far side when a title is present.

## useCollapsiblePanel.js

### `useCollapsiblePanel.js#useCollapsiblePanel`

Three states: locked (default -- full width, pushes content), collapsed (narrow rail, frees up
horizontal space) and floating (collapsed's rail hovered -- temporarily widens back out as an
overlay, without reflowing content, so the user can glance at it without committing to
re-locking). Shared by the nav Sidebar and any other CollapsiblePanel usage (see that
component's own comment) -- extracted from SidebarViewModel, which now composes this plus its
own nav-specific concerns (schemaPath/isSchemaActive) rather than owning the state machine
itself.

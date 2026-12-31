# ntrloc-admin-ui/src/global/viewmodel

Comments moved out of this directory's code: the originals of what was cut or reworded there, and pointers into the
design documents. See [the concordance README](../../../README.md).

## WorkspaceContext.jsx

### `WorkspaceContext.jsx#NO_CHANGES`

Where this tab is working: which changeset its changes go into (none: live, read-only where changes must go through
a changeset), and which sandbox it's in (none: live). Two independent choices (docs/ntrloc-conformance-discussion-
notes.md §22): a changeset is a held set of changes, for admins, applied to live as a whole; a sandbox is an
environment overlaying live, optionally showing a changeset, where invited users work. The choice belongs to the
tab, not the user or the server, and is held in memory only, so a reload returns the tab to live.

Views take what they need from here: Access reads and changes through the changeset; Search and items read through
the sandbox (/api/sandbox/{id}/...). A sandbox owns the changeset attached to it (docs/ntrloc-changesets-plan.md
Phase 5): the tab works in it there and nowhere else, so entering the sandbox works in its changeset, choosing it
from live enters its sandbox, and in a sandbox with none, the changeset chosen or started is attached to it. Closing
the sandbox detaches it: the tab is back in live, still working in it.

What the changeset changes (for an admin) is kept here too, for the marks that lead to each change; a view that
changes something in it calls reloadChanges, or changesetEdited if other views showing it should read it again
(changesetRevision counts these). A change to it from anywhere (another admin, another tab) does the same, pushed.

### `WorkspaceContext.jsx#WorkspaceProvider`

References: notes §51

### `WorkspaceContext.jsx#WorkspaceProvider`

References: docs/ntrloc-changesets-plan.md step 5.8

## useDelayedLoading.js

### `useDelayedLoading.js#useDelayedLoading`

Avoids spinner flicker on fast delegate calls -- only reports loading once it's
stayed true for longer than delayMs, and clears immediately once it goes false.
oxlint's react(set-state-in-effect) flags the immediate-false branch below; that
rule is aimed at effects that just mirror a prop into state for no reason, which
isn't this -- the effect also owns the timer, so it can't be replaced by deriving
state during render.

## useTheme.js

### `useTheme.js#useTheme`

The current *effective* theme ('light' | 'dark') and a way to flip it -- index.css's own
:root[data-theme='...'] rules (see that file) are what actually repaint the page; this hook's job
is only to read where things already stand (data-theme if ever set, else light only if the OS prefers it) and
keep the DOM attribute + localStorage + this component's own re-render in sync when toggled.
Deliberately a plain two-state toggle, not a three-way system/light/dark picker -- once touched,
an explicit choice always wins over the OS preference from then on; there's no "back to system
default" affordance because AccountView's own switch (see that file) doesn't offer one.

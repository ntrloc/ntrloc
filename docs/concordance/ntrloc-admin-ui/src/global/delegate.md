# ntrloc-admin-ui/src/global/delegate

Comments moved out of this directory's code: the originals of what was cut or reworded there, and pointers into the
design documents. See [the concordance README](../../../README.md).

## CategoryDelegate.js

### `CategoryDelegate.js`

References: docs/ntrloc-changesets-plan.md Phase 3

## ClusterEventDelegate.js

### `ClusterEventDelegate.js`

One shared EventSource for the whole app, opened only once the page has fully finished loading
(window 'load', not on React mount) so it never competes with other page resources for one of the
browser's limited per-origin HTTP/1.1 connections while the page is still coming up.

Event types are hardcoded for now (just schemaChanged) -- the eventual design has this list built
from the union of the core UI's own needs plus whatever admin-ui-extensions declare wanting, but
that's not built yet; see ClusterEventController on the backend for the server side of this same
"start simple" step.

## PipelineDelegate.js

### `PipelineDelegate.js`

References: docs/ntrloc-changesets-plan.md Phase 3

## WorkspaceDelegate.js

### `WorkspaceDelegate.js`

References: docs/ntrloc-changesets-plan.md, notes §22

### `WorkspaceDelegate.js#fetchSandboxCategoryStatus`

References: docs/ntrloc-changesets-plan.md step 5.7

### `WorkspaceDelegate.js#reconcileGroupChange`

References: docs/ntrloc-system-model-notes.md §13.4.1

## draftAddress.js

### `draftAddress.js#attachedTo`

References: docs/ntrloc-changesets-plan.md Phase 5

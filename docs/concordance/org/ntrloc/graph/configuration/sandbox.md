# org.ntrloc.graph.configuration.sandbox

Comments moved out of this package's code: the originals of what was cut or reworded there, and pointers into the
design documents. See [the concordance README](../../../../README.md).

## SandboxController

### `SandboxController`

References: docs/ntrloc-changesets-plan.md step 0.3

### `SandboxController#attach(UUID, AttachRequest, Authentication)`

References: docs/ntrloc-changesets-plan.md Phase 5

## SandboxRecord

### `SandboxRecord`

References: docs/ntrloc-changesets-plan.md

## SandboxScope

### `SandboxScope`

References: docs/ntrloc-system-model-notes.md §9.1

## SandboxService

### `SandboxService`

The sandbox registry (docs/ntrloc-changesets-plan.md): admins start sandboxes and invite non-admins into them.
Admins reach every sandbox and are never invited; a non-admin reaches only the sandboxes they're invited to.
A sandbox owns the changeset attached to it (Phase 5): attached when the sandbox starts, or later to one that has
none; one sandbox per changeset. Closing the sandbox detaches it, open in live; discarding it from the sandbox
leaves the sandbox showing live as it is. The only writer of SandboxStore.

## SandboxStoreReader

### `SandboxStoreReader#findOpenShowing(UUID)`

References: docs/ntrloc-changesets-plan.md Phase 5

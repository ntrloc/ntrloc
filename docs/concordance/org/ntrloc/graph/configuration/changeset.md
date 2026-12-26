# org.ntrloc.graph.configuration.changeset

Comments moved out of this package's code: the originals of what was cut or reworded there, and pointers into the
design documents. See [the concordance README](../../../../README.md).

## ChangesetApplyService

### `ChangesetApplyService`

References: docs/ntrloc-system-model-notes.md §7.2.1

### `ChangesetApplyService#apply(ChangesetScope)`

References: docs/ntrloc-changesets-plan.md Phase 5

### `ChangesetApplyService#apply(ChangesetScope)`

References: docs/ntrloc-system-model-notes.md §13.4

## ChangesetAttachments

### `ChangesetAttachments`

References: docs/ntrloc-changesets-plan.md Phase 5

## ChangesetChangeLog

### `ChangesetChangeLog`

References: docs/ntrloc-system-model-notes.md §13.6

## ChangesetCloneService

### `ChangesetCloneService`

References: docs/ntrloc-changesets-plan.md step 5.8

## ChangesetController

### `ChangesetController`

References: docs/ntrloc-changesets-plan.md step 0.2

### `ChangesetController#cloneChangeset(ChangesetScope, CreateChangesetRequest)`

References: docs/ntrloc-changesets-plan.md step 5.8

## ChangesetIdMap

### `ChangesetIdMap`

References: docs/ntrloc-changesets-plan.md step 5.8

## ChangesetImpactService

### `ChangesetImpactService`

What applying a changeset would do (docs/ntrloc-changesets-plan.md Phases 2 and 3): for each person, what they'd gain
and lose -- their roles, and their groups, as live has them now against as the changeset has them -- and the
configuration warnings it would add or clear; and, for each item type whose pipeline it changes, how many of its
items the changeset's pipeline would categorize differently from live's (they don't move on apply: only when next
changed or recalculated). Read-only: nothing here changes anything. Admins see everything either way, and are left out.

## ChangesetReconcileController

### `ChangesetReconcileController#reconcileRole(ChangesetScope, RoleReconcileRequest)`

References: §51

### `ChangesetReconcileController#reconcileOverride(ChangesetScope, OverrideReconcileRequest)`

References: §51

### `ChangesetReconcileController#impact(ChangesetScope)`

References: docs/ntrloc-changesets-plan.md Phase 2

### `ChangesetReconcileController#acknowledge(ChangesetScope, AcknowledgeRequest)`

References: docs/ntrloc-system-model-notes.md §13.6

### `ChangesetReconcileController#log(ChangesetScope)`

References: docs/ntrloc-system-model-notes.md §13.6

### `ChangesetReconcileController#reconcile(ChangesetScope, ReconcileRequest)`

References: docs/ntrloc-system-model-notes.md §13.4, §51

## ChangesetRecord

### `ChangesetRecord`

References: docs/ntrloc-changesets-plan.md, docs/ntrloc-system-model-notes.md §13.6

## ChangesetScope

### `ChangesetScope`

References: docs/ntrloc-system-model-notes.md §9.1

## ChangesetScopeResolver

### `ChangesetScopeResolver`

References: docs/ntrloc-changesets-plan.md Phase 5

## ChangesetService

### `ChangesetService`

References: docs/ntrloc-changesets-plan.md

### `ChangesetService#attachmentOf(UUID)`

References: docs/ntrloc-changesets-plan.md Phase 5

### `ChangesetService#startClone(ChangesetRecord, String, NtrlocPrincipal, ChangesetIdMap)`

References: docs/ntrloc-changesets-plan.md step 5.8

### `ChangesetService#versionOf(UUID, String)`

References: docs/ntrloc-conformance-discussion-notes.md §51

### `ChangesetService#holdForChange(ChangesetScope, String, String)`

References: §51

### `ChangesetService#unacknowledgedLiveChanges(ChangesetScope)`

References: docs/ntrloc-system-model-notes.md §13.6

### `ChangesetService#copyLiveChangeAcknowledgements(UUID, UUID)`

References: docs/ntrloc-changesets-plan.md step 5.8

## ChangesetTopics

### `ChangesetTopics`

References: notes §13.1

## LiveChange

### `LiveChange`

References: docs/ntrloc-system-model-notes.md §13.6

## LiveChangeAcknowledgementStore

### `LiveChangeAcknowledgementStore`

References: docs/ntrloc-system-model-notes.md §13.6

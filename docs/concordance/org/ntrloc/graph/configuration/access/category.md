# org.ntrloc.graph.configuration.access.category

Comments moved out of this package's code: the originals of what was cut or reworded there, and pointers into the
design documents. See [the concordance README](../../../../../README.md).

## CategoryAdminController

### `CategoryAdminController`

References: docs/ntrloc-changesets-plan.md Phase 3

## CategoryRecalculations

### `CategoryRecalculations`

References: docs/ntrloc-changesets-plan.md step 5.6

## CategoryStore

### `CategoryStore`

References: docs/ntrloc-drafts-plan.md step 1.1

### `CategoryStore#createCategory(UUID, String, String, String, UUID)`

scope_kind/scope_id are mandatory at creation -- a category's scope is what makes its property/
link-perspective grants meaningful at all (see docs/ntrloc-marker-admin-ui-design-notes.md).
Deeper validation (does scope_id actually resolve to a real item/trait/perspective, are
referenced properties/perspectives actually within scope) is deliberately not implemented yet --
this pass is the schema/grant-shape refactor; scope *enforcement* is later, separately-scoped
work per the design doc's own sequencing.

### `CategoryStore#updateCategory(UUID, String, String)`

Name/description only -- scope is immutable after creation (see the design doc: scope is
what a category's grants are validated against, so changing it out from under existing grants
would silently invalidate them). The grants view keys everything by category id, never by
name/description, so nothing to rebuild there.
Empty when there's no such category -- e.g. someone else deleted it meanwhile.

## ChangesetCategories

### `ChangesetCategories`

References: docs/ntrloc-changesets-plan.md Phase 3

## ChangesetCategoryAdminController

### `ChangesetCategoryAdminController`

References: docs/ntrloc-changesets-plan.md Phase 3, §51

## ChangesetCategoryService

### `ChangesetCategoryService`

References: docs/ntrloc-changesets-plan.md Phase 3, §51

### `ChangesetCategoryService#createdCategoryIds(UUID)`

References: docs/ntrloc-changesets-plan.md step 5.8

## ManualCategoryAssignmentService

### `ManualCategoryAssignmentService`

Minimal, direct category assignment -- ledgered and posted to the register like any other
mutation, but deliberately decoupled from the mutation-validation pipeline and from *how*
categories get assigned automatically (see the category decision pipeline / PipelineAppliedCategory for
that). Every category change made through this service is manual by construction --
ManuallyAppliedCategory requires both who did it and why, so both are required parameters here too.

Items only -- categories never apply to links (see docs/ntrloc-marker-admin-ui-design-notes.md,
"Decision: categories apply to items only").

Takes a real NtrlocPrincipal, not a bare user id -- same reasoning as every other top-level
principal-accepting method (docs/ntrloc-principal-enforcement-plan.md, Part C): the coordinator
itself never reads SecurityContextHolder, so whoever calls this must already hold a resolved
principal. principal.id() feeds both the ledger entry's own created_by (Part E) and
ManuallyAppliedCategory's own payload-level userId.

## SandboxCategories

### `SandboxCategories`

References: docs/ntrloc-changesets-plan.md step 5.7

## SandboxCategoryController

### `SandboxCategoryController`

References: docs/ntrloc-changesets-plan.md step 5.7

## SandboxCategoryStore

### `SandboxCategoryStore`

References: docs/ntrloc-changesets-plan.md step 5.7

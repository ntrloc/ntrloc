# org.ntrloc.graph.configuration.access.category (tests)

Comments moved out of this package's code: the originals of what was cut or reworded there, and pointers into the
design documents. See [the concordance README](../../../../../../README.md).

## BackgroundRecalculationIntegrationTest

### `BackgroundRecalculationIntegrationTest`

References: docs/ntrloc-changesets-plan.md step 5.6

## ChangesetCategoriesIntegrationTest

### `ChangesetCategoriesIntegrationTest`

References: docs/ntrloc-changesets-plan.md Phase 3

## ManualCategoryAssignmentServiceIntegrationTest

### `ManualCategoryAssignmentServiceIntegrationTest`

References: docs/ntrloc-marker-admin-ui-design-notes.md

### `ManualCategoryAssignmentServiceIntegrationTest#removeItemCategory_removesFromRegisterAndWritesLedgerEntry()`
At `Long ledgerRows = jdbcClient.sql(""`

Both add and remove write an ITEM_UPDATE entry now (categories are a facet, not their own
entry type) -- entry_type alone can't distinguish them, so this checks the payload's
categoriesRemoved facet specifically for this category. categoriesRemoved is an array of
CategoryAttribution objects (not bare category-id strings), so this has to look inside each
element rather than use jsonb's top-level string-array `?` existence operator.

## SandboxCategoriesIntegrationTest

### `SandboxCategoriesIntegrationTest`

References: docs/ntrloc-changesets-plan.md step 5.7

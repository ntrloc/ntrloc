# org.ntrloc.graph.configuration.access.group (tests)

Comments moved out of this package's code: the originals of what was cut or reworded there, and pointers into the
design documents. See [the concordance README](../../../../../../README.md).

## ChangesetGroupConflictsIntegrationTest

### `ChangesetGroupConflictsIntegrationTest`

References: docs/ntrloc-system-model-notes.md §13.4.1

### `ChangesetGroupConflictsIntegrationTest#liveMovingAGroupTheChangesetMoved_isAConflict_aboutTheWholeGroup()`

References: docs/ntrloc-changesets-plan.md Phase 4

## ChangesetGroupsIntegrationTest

### `ChangesetGroupsIntegrationTest`

References: docs/ntrloc-drafts-plan.md step 2.4

## UserGroupAdminControllerIntegrationTest

### `UserGroupAdminControllerIntegrationTest`

Covers UserGroupAdminController: live's groups and their members, read-only. Reuses
AuthorizationTestDataInitializer's standing fixture (root=admin, alice=non-admin) for
admin-check tests -- see AccessAdminControllerIntegrationTest's own comment on why that's safe
to read without risking cross-test contamination. Every created group/user below gets a
UUID-suffixed name/email, so nothing here collides with that fixture or with other test
methods sharing the same singleton Postgres container (see AbstractIntegrationTest's own
comment).

### `UserGroupAdminControllerIntegrationTest#liveGroups_cantBeChangedHere()`

References: docs/ntrloc-changesets-plan.md Phase 4

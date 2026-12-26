# org.ntrloc.graph.configuration.access.role

Comments moved out of this package's code: the originals of what was cut or reworded there, and pointers into the
design documents. See [the concordance README](../../../../../README.md).

## ChangesetRoleAdminController

### `ChangesetRoleAdminController`

References: docs/ntrloc-changesets-plan.md step 1.2, docs/ntrloc-conformance-discussion-notes.md §51

## ChangesetRoleService

### `ChangesetRoleService`

References: docs/ntrloc-changesets-plan.md Phase 1

### `ChangesetRoleService.VersionedRole`

References: docs/ntrloc-conformance-discussion-notes.md §51

### `ChangesetRoleService#createdRoleIds(UUID)`

References: docs/ntrloc-changesets-plan.md step 5.8

## ChangesetRoles

### `ChangesetRoles`

References: docs/ntrloc-changesets-plan.md step 1.2

## Role

### `Role`

References: docs/ntrloc-roles-plan.md

### `Role.RoleBinaryLink`

References: docs/ntrloc-binary-space-plan.md §5.3

## RoleAdminController

### `RoleAdminController`

References: docs/ntrloc-roles-plan.md C.1, docs/ntrloc-changesets-plan.md step 1.3

### `RoleAdminController#warnings(UUID, Authentication)`

References: docs/ntrloc-roles-plan.md D.2

### `RoleAdminController#unseen(UUID, Authentication)`

References: docs/ntrloc-roles-plan.md D.1

## RoleChecks

### `RoleChecks`

References: docs/ntrloc-roles-plan.md B.2

### `RoleChecks#checkLinkChange(UUID, Set, ProposedLinkChange, Predicate)`

References: docs/ntrloc-roles-plan.md B.4

### `RoleChecks#checkBinaryLinkChange(UUID, Set, ProposedBinaryLinkChange, Set)`

References: docs/ntrloc-binary-space-plan.md §5.3

## RoleCompiler

### `RoleCompiler`

References: docs/ntrloc-roles-plan.md A.3

### `RoleCompiler#grantsView(List, List, AdminSchemaView)`

References: docs/ntrloc-changesets-plan.md step 5.3

## RoleService

### `RoleService`

References: docs/ntrloc-roles-plan.md

## RoleStore

### `RoleStore`

The Role Store: roles (authorization_role and its child tables) and their assignments
(docs/ntrloc-roles-plan.md A.1). A role is written and read whole; replacing one rewrites its children.
Reads through RoleStoreReader, writes through RoleStoreWriter.

The roles a user holds, asked on every create and edit, are answered from an in-memory snapshot of every role
and assignment, loaded when first asked for. Any committed role write clears it here and, through a cluster
topic, on the other nodes; so does an applied schema change, since deleting an item type deletes its roles by
cascade. Everything else reads the database.

### `RoleStore#LIVE_TYPE`

References: docs/ntrloc-schema-evolution-plan.md

## RoleStoreReader

### `RoleStoreReader#getRoleIdsOfRemovedItemTypes()`

References: docs/ntrloc-schema-evolution-plan.md

## RoleValidator

### `RoleValidator`

References: docs/ntrloc-roles-plan.md A.2

## RoleWarnings

### `RoleWarnings`

References: docs/ntrloc-roles-plan.md D.2

### `RoleWarnings#unseen(UUID)`

References: docs/ntrloc-roles-plan.md D.1

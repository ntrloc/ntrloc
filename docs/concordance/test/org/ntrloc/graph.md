# org.ntrloc.graph (tests)

Comments moved out of this package's code: the originals of what was cut or reworded there, and pointers into the
design documents. See [the concordance README](../../../README.md).

## ArchitectureRulesTest

### `ArchitectureRulesTest`

References: docs/ntrloc-architecture-rationalization.md §2

### `ArchitectureRulesTest#onlyTheMutationProcessorCallsTheCoordinator`

§5.2: one write path. Item and link changes, transitions included, go through MutationRequestProcessor.
ManualCategoryAssignmentService is a known second path (§8), allowed here so the exception stays visible.

### `ArchitectureRulesTest#accessDoesNotDependOnSecurity`

§7: Access answers permission questions about a principal; it doesn't depend on how that principal
was authenticated or resolved. (The access admin controllers and startup initializers, which look
up users and groups, are I/O and may.)

### `ArchitectureRulesTest#CHANGESET_PACKAGE`

References: docs/ntrloc-changesets-plan.md step 0.1, notes §9.3, §13.1, docs/ntrloc-package-structure-plan.md §2.6

### `ArchitectureRulesTest#theLivePathNeverRefersToChangesetsOrSandboxes`

§9.3: the live path has no changeset or sandbox code in it. Live never consults, waits on or pushes to them.

### `ArchitectureRulesTest#changesetCodeReachesTheClusterOnlyThroughChangesetTopics`

Notes §13.1: a changeset learns what live did only by comparing itself with live, never by listening, so
it can't hold up or break live's events. Its cluster topics come only through ChangesetTopics, which names
them all under "changeset."; sandboxes use none.

### `ArchitectureRulesTest#usersAndGroupsChangeOnlyThroughUserService`

Notes §13.6: a change to users or groups and its changelog entry commit together, so every one goes
through UserService, whose methods are transactional (UserStore writes the entry).

### `ArchitectureRulesTest#storesNeverStartTransactions(JavaClasses)`

§8.6: stores own their storage, not transactions. The logical layer decides where a transaction
starts and ends; a store method needing atomicity requires one (Propagation.MANDATORY) without
starting it.

### `ArchitectureRulesTest#theItemRegisterDoesntUseItsProjectionsOrMutations`

Plan §3.2: a kind's root (its store, and the executor that runs a resolved query against it) sits below the
projections and mutations over it, and never uses them.

### `ArchitectureRulesTest#binarySpacesInternalsStayInside`

References: §4

### `ArchitectureRulesTest#onlyBinaryStoreUsesTheStorageAdapter`

Rationalization §5: a binary's bytes are reached only through BinaryStore, which owns the storage adapter.

### `ArchitectureRulesTest#onlySecretStoreUsesTheCipher`

Plan §6.4: the only way to keep a secret is through SecretStore, which alone uses the (package-private) cipher.

### `ArchitectureRulesTest#GRAPH`

References: docs/ntrloc-package-structure-plan.md §2.4, §2.6

## TestRoles

### `TestRoles`

References: docs/ntrloc-roles-plan.md A.4

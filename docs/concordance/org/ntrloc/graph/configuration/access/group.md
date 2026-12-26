# org.ntrloc.graph.configuration.access.group

Comments moved out of this package's code: the originals of what was cut or reworded there, and pointers into the
design documents. See [the concordance README](../../../../../README.md).

## ChangesetGroupReconciler

### `ChangesetGroupReconciler`

References: docs/ntrloc-system-model-notes.md §13.4.1

### `ChangesetGroupReconciler.Kind#CONFLICT`

References: docs/ntrloc-changesets-plan.md Phase 4

## ChangesetGroupStore

### `ChangesetGroupStore`

References: docs/ntrloc-drafts-plan.md step 2.4

## ChangesetGroups

### `ChangesetGroups`

References: docs/ntrloc-drafts-plan.md step 2.4

## ChangesetUserGroupsAdminController

### `ChangesetUserGroupsAdminController`

References: docs/ntrloc-changesets-plan.md Phase 4, §51

## ChangesetUserService

### `ChangesetUserService`

References: docs/ntrloc-drafts-plan.md step 2.4

### `ChangesetUserService#versionOf(UUID, UUID)`

References: §51

### `ChangesetUserService#createGroup(ChangesetScope, String, UUID)`

References: docs/ntrloc-changesets-plan.md Phase 4

### `ChangesetUserService#changes(ChangesetScope)`

References: docs/ntrloc-system-model-notes.md §13.4.1

### `ChangesetUserService#reconcileGroup(ChangesetScope, UUID, String, Resolution, String)`

References: docs/ntrloc-system-model-notes.md §13.4.1

### `ChangesetUserService#settling(ChangesetScope, UUID, String, Runnable)`

References: §13.4.1

### `ChangesetUserService#createdGroupIds(UUID)`

References: docs/ntrloc-changesets-plan.md step 5.8

## DefaultUserGroupInitializer

### `DefaultUserGroupInitializer`

@DependsOnDatabaseInitialization (not a literal @DependsOn on Flyway's own bean name) is Boot's
purpose-built mechanism for this: FlywayAutoConfiguration already @Imports
DatabaseInitializationDependencyConfigurer, which wires a real BeanDefinition-level dependsOn
from any bean carrying this annotation onto whatever DatabaseInitializerDetector finds (Flyway's
migration bean) -- guaranteed ordering, not an assumption about JdbcClient bean wiring. Needed
because ensureUserGroupExists() below is the only DML left running at boot now that schema_* tables
are Flyway-managed rather than always-already-there via the old *Initializer @PostConstruct DDL.

### `DefaultUserGroupInitializer#addUserToDefaultUserGroup(UUID)`

Every user-creation path (UserAdminController, LocalAccountSeeder, and the tests' seeding)
must call this so nobody ends up uncovered until the next
restart's populateAfterStartup backfill catches them -- addUserToUserGroup is itself idempotent
(ON CONFLICT DO NOTHING) so calling this twice for the same user is harmless. A caller that
constructor-injects DefaultUserGroupInitializer is guaranteed ensureUserGroupExists() has already run
(Spring fully initializes a bean, @PostConstruct included, before handing it to a dependent
bean's constructor), so getDefaultUserGroupId() below never races the group's own creation.

## UserGroupAdminController

### `UserGroupAdminController`

References: docs/ntrloc-changesets-plan.md Phase 4

## UserGroupStore

### `UserGroupStore`

References: docs/ntrloc-drafts-plan.md step 2.3

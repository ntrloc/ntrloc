# org.ntrloc.graph.process.engine (tests)

Comments moved out of this package's code: the originals of what was cut or reworded there, and pointers into the
design documents. See [the concordance README](../../../../../README.md).

## EventSubscriptionDataManagerImplIntegrationTest

### `EventSubscriptionDataManagerImplIntegrationTest`

Covers EventSubscriptionDataManagerImpl's CRUD/finder logic directly, same style as
JobDataManagerImplIntegrationTest -- run inside a Flowable command via
ManagementService.executeCommand(). process_event_subscription is a shared table with no
per-row test-scoping column, so every test gives its own rows a UUID-suffixed event
name/execution id/process definition id and filters on that, never a shared literal, staying
isolated from whatever other test methods have left in the same singleton Postgres container
(see AbstractIntegrationTest's own comment on why the container isn't per-class).

## ExecutionDataManagerImplIntegrationTest

### `ExecutionDataManagerImplIntegrationTest`

Covers ExecutionDataManagerImpl's CRUD/finder logic directly, same style as
JobDataManagerImplIntegrationTest -- run inside a Flowable command via
ManagementService.executeCommand(). process_execution is a shared table with no per-row
test-scoping column, so every test gives its own rows a UUID-suffixed processInstanceId/
parentId and filters on that, never a shared literal.

## ExternalWorkerJobDataManagerImplIntegrationTest

### `ExternalWorkerJobDataManagerImplIntegrationTest`

Covers ExternalWorkerJobDataManagerImpl's own overrides (jobKind/newEntity/entityType/lock
accessors) and its real finder/mutator surface (findJobsToExecute, findExpiredJobs,
bulkUpdateJobLockWithoutRevisionCheck, resetExpiredJob, deleteJobsByExecutionId) -- the shared
CRUD it inherits from AbstractJobDataManager is already covered via
JobDataManagerImplIntegrationTest, so this class's own tests focus on what's specific to it.
Nothing in this app dispatches external worker tasks (see the class's own comment), so every
row here is manufactured directly through the DataManager.

## HistoryJobDataManagerImplIntegrationTest

### `HistoryJobDataManagerImplIntegrationTest`

Covers HistoryJobDataManagerImpl's CRUD/finder logic, same style as
JobDataManagerImplIntegrationTest -- run inside a Flowable command via
ManagementService.executeCommand(), which ProcessSession resolves regardless of which entity
kind is in play. Async history is never enabled (see ProcessEngineConfig's own comment: no code
path in this app currently creates a history job), so every row here is manufactured directly
through the DataManager rather than via any real engine trigger.

findJobsToExecute/findExpiredJobs scan every HISTORY-kind row with no id filter, so -- same
contamination risk as any shared-table finder against the singleton Postgres container (see
AbstractIntegrationTest's own comment) -- tests that exercise them only assert that their own
known ids are present/absent among the results, never that the results are exactly one row.

## IdentityLinkDataManagerImplIntegrationTest

### `IdentityLinkDataManagerImplIntegrationTest`

Covers IdentityLinkDataManagerImpl's CRUD/finder logic directly, same style as
JobDataManagerImplIntegrationTest -- run inside a Flowable command via
ManagementService.executeCommand(). process_task_identitylink is a shared table with no
per-row test-scoping column, so every test gives its own rows a UUID-suffixed taskId/
processInstanceId and filters on that, never a shared literal.

## JobDataManagerImplIntegrationTest

### `JobDataManagerImplIntegrationTest`

Covers AbstractJobDataManager's shared CRUD/finder/optimistic-locking logic via its two most
illustrative concrete subclasses: JobDataManagerImpl (models lock fields for real, adds its own
due/expired-job finders) and DeadLetterJobDataManagerImpl (inherits AbstractJobDataManager's
no-op lock accessors unchanged -- see that class's own class comment on why). Both classes are
plain `new X()` instances wired straight into Flowable's engine config (JobServiceConfigurator),
not Spring beans, so they're constructed directly here too -- their behavior only depends on an
active Flowable command context (Context.getCommandContext()), which
ManagementService.executeCommand(...) provides, not on anything Spring-injected.

## ProcessDefinitionDataManagerImplIntegrationTest

### `ProcessDefinitionDataManagerImplIntegrationTest`

Covers ProcessDefinitionDataManagerImpl's CRUD/finder logic directly (same style as
JobDataManagerImplIntegrationTest -- run inside a Flowable command via
ManagementService.executeCommand()), plus findProcessDefinitionsByQueryCriteria/
findProcessDefinitionCountByQueryCriteria via the real RepositoryService query DSL rather than
constructing ProcessDefinitionQueryImpl by hand -- see DecisionDataManagerImplIntegrationTest's
class comment for why that's the actual production entry point for those two methods.

create()/findById()/insert()/findLatestProcessDefinitionByKey()/most of the query-criteria
filters are already exercised elsewhere (real process deployment fixtures) -- this test targets
specifically what jacoco showed as still uncovered: update()'s revision-checked write,
delete(), the *AndTenantId/derived/parentDeployment delegate and stub methods, and the
query-criteria filters (ids/keyLike/name/nameLike/version comparisons) nothing else happened to
exercise. process_definition is a shared table, so every test gives its own rows a
UUID-suffixed key/deploymentId and filters on that, never a shared literal.

## ProcessEngineIntegrationTest

### `ProcessEngineIntegrationTest#helloWorldProcessRunsToCompletion()`
At `Task task = taskService.createTaskQuery()`

helloWorld ends in a User Task ("Review Greeting"), a genuine wait state -- the process
legitimately pauses here rather than reaching the end event on its own, so completion
requires claiming and completing it, same as userTaskClaimAndCompleteAdvancesProcessToCompletion
below. instance itself is a snapshot from startProcessInstanceByKey and won't reflect
this, hence no isEnded() check here -- the executions/variables == 0 assertions below
are the real proof completion actually happened.

### `ProcessEngineIntegrationTest#helloWorldProcessRunsToCompletion()`
At `long deployments = jdbcClient.sql("SELECT COUNT(*) FROM process_deployment WHERE id = :id")`

Repository-level entities (deployment/resource) persist independently of any single
process instance's lifecycle -- proves the custom Deployment/Resource DataManagers are
genuinely in effect, not just the runtime ones. Scoped to this specific deployment
(not a whole-table count): other tests (e.g. ProcessAdminControllerIntegrationTest)
deploy their own unrelated processes in this shared test database. The resources count
is further scoped to hello-world's own resource name -- ProcessEngineConfig bundles
hello-world into the same single deployment as the rest of ntrloc.deploymentResources
(all deployed together via one setDeploymentResources() call), so this deployment
legitimately contains more than just hello-world's own resource(s).

### `ProcessEngineIntegrationTest#repositoryServiceListsDeployedProcessDefinitions()`

Exercises RepositoryService's real query API (createProcessDefinitionQuery()), not just
the direct table counts above -- this is the path an admin UI "list definitions" screen
actually uses, and findProcessDefinitionsByQueryCriteria() was, until now, stubbed to
always return an empty list regardless of what was deployed. Scoped to the helloWorld key
throughout (not an unfiltered list()): other tests deploy their own unrelated processes in
this shared test database.

### `ProcessEngineIntegrationTest#noFlowableDefaultTablesExist()`

The actual acceptance criterion for the zero-MyBatis work (docs/ntrloc-workflow-summary.md
Section 6): Flowable's own schema management must never run, so none of its ACT_*/FLW_*
tables get created -- not just "unused," genuinely absent. Runs after the engine has already
booted and deployed/started a process (via the other tests' shared context), so this also
catches a table only ever created lazily on first real use, not just at engine startup.

### `ProcessEngineIntegrationTest#userTaskClaimAndCompleteAdvancesProcessToCompletion()`

helloWorld's own "reviewGreeting" user task (candidateGroups="reviewers") is exactly why
helloWorldProcessRunsToCompletion's isEnded() assertion fails -- the process legitimately
blocks there. This exercises the other side: claim/complete against that same task, driving
the process the rest of the way to completion and proving TaskDataManagerImpl and the
candidate/assignee identity-link handling (process_task_identitylink) work end-to-end, not
just insert().

### `ProcessEngineIntegrationTest#messageStartEventDispatchesToWaitingProcessDefinition()`

Deploys its own tiny fixture rather than reusing hello-world.bpmn20.xml -- message start
events are otherwise untested anywhere in this codebase. Proves EventSubscriptionDataManagerImpl
actually round-trips a deploy-time subscription row and that
findMessageStartEventSubscriptionByName resolves it for real dispatch, not just that the
table exists (Section 4/5's actual load-bearing claim).

## PropertyDataManagerImplIntegrationTest

### `PropertyDataManagerImplIntegrationTest`

Covers PropertyDataManagerImpl's CRUD/finder logic directly, same style as
JobDataManagerImplIntegrationTest -- run inside a Flowable command via
ManagementService.executeCommand(). A property's id *is* its name (see the class's own comment
on why setId() is never called), so insert() here always goes through setName() only.
process_property is a shared table with no per-row test-scoping column, so every test gives its
own rows a UUID-suffixed name and filters on that, never a shared literal.

## TaskDataManagerImplIntegrationTest

### `TaskDataManagerImplIntegrationTest`

Covers TaskDataManagerImpl's remaining uncovered surface: findTasksByProcessInstanceId, the
scope/subScope and native-query stubs, findTaskCountByQueryCriteria, and whereClause()'s
assignee/candidateUser/candidateGroups OR-group logic (see that method's own comment on why the
OR-group semantics are load-bearing, not incidental). findTasksByQueryCriteria's plain taskId()
path and the base CRUD are already covered elsewhere (TaskAdminController's own tests). Uses the
real TaskService.createTaskQuery() fluent API for the OR-group tests -- same reasoning as
DecisionDataManagerImplIntegrationTest's use of DmnRepositoryService: that's the actual
production entry point for findTasksByQueryCriteria/findTaskCountByQueryCriteria, and it runs
its own command internally so no executeCommand() wrapping is needed for those tests.
process_task is a shared table, so every test gives its own rows a UUID-suffixed
processInstanceId/assignee and filters on that, never a shared literal.

## TimerJobDataManagerImplIntegrationTest

### `TimerJobDataManagerImplIntegrationTest`

Covers TimerJobDataManagerImpl's own overrides and its real finder/mutator surface -- the shared
CRUD it inherits from AbstractJobDataManager is already covered via
JobDataManagerImplIntegrationTest, so this class's own tests focus on what's specific to it:
findJobsToExecute's added due-date filter, and bulkDeleteWithoutRevision (not present on
ExternalWorkerJobDataManagerImpl).

## VariableInstanceDataManagerImplIntegrationTest

### `VariableInstanceDataManagerImplIntegrationTest`

Covers VariableInstanceDataManagerImpl's CRUD/finder logic directly, same style as
JobDataManagerImplIntegrationTest -- run inside a Flowable command via
ManagementService.executeCommand(). findVariablesInstancesByQuery/findVariablesInstanceByQuery
are exercised via InternalVariableInstanceQueryImpl's own fluent list()/singleResult() -- the
real production entry point Flowable's own execution/variable-scope loading code calls (see the
class's own comment on why this path is load-bearing, not stubbed like the other query
surfaces). process_variable is a shared table, so every test gives its own rows a UUID-suffixed
executionId and filters on that, never a shared literal.

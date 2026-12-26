# org.ntrloc.graph.process.engine

Comments moved out of this package's code: the originals of what was cut or reworded there, and pointers into the
design documents. See [the concordance README](../../../../README.md).

## AbstractJobDataManager

### `AbstractJobDataManager`

Shared CRUD/finder logic for the five AbstractRuntimeJobEntity-shaped job kinds (Job, TimerJob,
SuspendedJob, DeadLetterJob, ExternalWorkerJob) -- all backed by one process_job table with a
job_kind discriminator (see V1_0_0_1__baseline.sql), matching this package's existing
process_task_identitylink discriminator convention. HistoryJob is different enough in shape (no
execution/process-instance fields at all) to warrant its own standalone class instead.

Lock fields (lock_owner/lock_expiration_time) only exist at the entity-interface level on the
JobInfoEntity-bound subset (Job/TimerJob/ExternalWorkerJob) -- a job is delocked before ever
moving to Suspended or DeadLetter, so those two override lockOwner()/setLockOwner()/
lockExpirationTime()/setLockExpirationTime() as no-ops; the table column just stays NULL for
those rows.
java.util.Date is unavoidable here: overrides Flowable's own Date-based entity API.

### `AbstractJobDataManager#insert(T)`

Flowable's own move* methods (DefaultJobManager, e.g. moveTimerJobToExecutableJob) implement a
job-kind transition as insert-the-new-kind-then-delete-the-old-kind, copying the *same* id across
(copyJobInfo: copyToJob.setId(copyFromJob.getId())) -- a pattern that only works if the two kinds
live in separate tables, so the same id can transiently exist in both. This table deliberately
uses one shared row per job (V1_0_0_1__baseline.sql's process_job comment: a kind change is
meant to be "a plain UPDATE of job_kind"), so a plain INSERT here collided with the still-present
old-kind row on the id primary key -- confirmed live: every AcquireTimerJobsRunnable poll cycle
threw "duplicate key value violates unique constraint process_job_pkey" and the timer job could
never be promoted to executable, so it never actually ran. ON CONFLICT DO UPDATE turns
Flowable's insert call into the
in-place kind-update the table was designed for; delete() below is scoped to this manager's own
job_kind so the old-kind manager's follow-up delete() can't then remove the row just upserted here.

## ActivityInstanceDataManagerImpl

### `ActivityInstanceDataManagerImpl`

Backs live "currently active activity" tracking (ACT_RU_ACTINST) with our own
process_activity_instance table -- mandatory, not optional cleanup: Flowable's
ContinueProcessOperation calls recordActivityStart/recordActivityEnd unconditionally on every
activity transition, no history-level gate, so a real implementation is needed the moment
Flowable's own default MyBatis table stops existing (the workflow persistence layer).
Query-object/native-query variants are stubbed -- nothing in this app queries activity instances
yet, only the finders recordActivityStart/recordActivityEnd/recordTaskCreated actually call.
java.util.Date is unavoidable here: overrides Flowable's own Date-based entity API.

### `ActivityInstanceDataManagerImpl#deleteActivityInstancesByProcessInstanceId(String)`

Evicts every matching row from the session before deleting -- see ProcessSession.evictAll's
class comment. Without this, an activity instance ended earlier in the same command (e.g. the
reviewGreeting user task, marked ended in-memory when its owning task completes) still has a
pending flush-update when the process instance itself finishes and this runs; flush() would
then try to UPDATE a row this DELETE already removed and throw a false optimistic-lock error.

## DeploymentDataManagerImpl

### `DeploymentDataManagerImpl`

Backs org.flowable.engine.repository.Deployment with our own process_deployment table instead
of Flowable's ACT_RE_DEPLOYMENT. Query-criteria/native-query finder methods are stubbed with
empty results -- unused by a single deployment (as in the tests' hello-world process); needed before
this supports the RepositoryService query API or multiple concurrent deployments.
java.util.Date is unavoidable here: overrides Flowable's own Date-based entity API.

## EventSubscriptionDataManagerImpl

### `EventSubscriptionDataManagerImpl`

Backs BPMN message/signal start-event subscriptions (ACT_RU_EVENT_SUBSCR) with our own
process_event_subscription table -- load-bearing, not cleanup: RuntimeService.
startProcessInstanceByMessage and signal dispatch
depend on this. Only the finder methods actually called by deployment-time subscription
management (EventSubscriptionManager) and message/signal dispatch are implemented for real --
compensate events, CMMN-scope variants, and lock-time methods are stubbed, matching this
package's existing convention (e.g. ExecutionDataManagerImpl). Tenants aren't modeled -- no
column, tenantId parameters are accepted but ignored, same as every other DataManager here.
java.util.Date is unavoidable here: overrides Flowable's own Date-based entity API.

## ExecutionDataManagerImpl

### `ExecutionDataManagerImpl`

Backs Flowable's Execution/ProcessInstance runtime state with our own process_execution table.
Covers exactly the single-linear-execution case (as in the tests' hello-world process: one root execution,
no children, no concurrency, no sub-processes). Query-object/native-query variants (the
ExecutionQuery/ProcessInstanceQuery API surface, not used by startProcessInstanceByKey) and
process-instance locking are stubbed -- needed before this supports RuntimeService's generic
query API or concurrent access to the same process instance.

Every finder routes through cacheOrMap() rather than mapRow() directly: the engine mutates an
execution in place (activity position, ended flag) across several lookups within one command,
and expects the *same* Java object back each time -- see ProcessSession's cache for why.

### `ExecutionDataManagerImpl#insert(ExecutionEntity)`
At `if (session().getCached(ExecutionEntity.class, entity.getId()) == entity) {`

Flowable's own engine code isn't always careful about calling insert() at most once per
entity within a command -- TakeOutgoingSequenceFlowsOperation.leaveFlowNode, for one,
calls executionEntityManager.insert() a second time on a child execution that
createChildExecution() already persisted internally just beforehand (unmodified
Flowable source, not something this app's code controls). MyBatis's DbSqlSession
tolerates this -- a second insert() of an entity it's already tracking as inserted this
session is a no-op there -- so this needs the same guard, or the second call's raw SQL
INSERT collides on the primary key. Identity check (not just id equality), since that's
the precise signature of "this exact object already went through insert() this command"
-- confirmed live: without this, every multi-outgoing-flow fork failed (Parallel Gateway
included, but also a plain activity with two outgoing sequence flows and no gateway at
all -- this isn't Parallel-Gateway-specific).

### `ExecutionDataManagerImpl#update(ExecutionEntity)`

Real optimistic locking (the workflow persistence layer): Flowable's own
parallel-gateway join safety and async-job-claim safety both depend entirely on this
REV_-column convention (bytecode-verified against flowable-engine/flowable-job-service) --
without it, two concurrently-arriving branches (or two nodes racing to claim the same job)
would both silently succeed instead of one losing and retrying.

### `ExecutionDataManagerImpl#delete(String)`

Real Flowable's variable cleanup (ExecutionEntityManagerImpl.deleteVariables, called from
deleteRelatedDataForExecution) is, confirmed live via bytecode, only reached from the same
explicit-cascade path as the event-subscription cleanup elsewhere in this package
(RuntimeService.deleteProcessInstance / deployment-cascade delete) -- never from normal
completion. Real Flowable gets away with this because ACT_RU_VARIABLE has a DB-level FK to
ACT_RU_EXECUTION; this app deliberately has no FKs (see V1_0_0_1__baseline.sql's process_* tables), so a
process's own variables (greeting, greetingLength, ... in hello-world) would otherwise
survive every normal completion forever. Confirmed empirically: helloWorldProcessRunsToCompletion
left exactly the 3 variables the diagram sets behind until this was added.

### `ExecutionDataManagerImpl#delete(ExecutionEntity)`
At `if (entity.getId().equals(entity.getProcessInstanceId())) {`

Flowable doesn't itself clean up process-instance-scoped identity links (type
"participant", written whenever a user claims/completes a task -- see
IdentityLinkDataManagerImpl's class comment) when a process completes normally via its
end event, only when explicitly removed via RuntimeService.deleteProcessInstance().
Confirmed empirically: they'd otherwise accumulate forever, unlike every other entity in
this app, which returns to zero rows once a process instance completes.

### `ExecutionDataManagerImpl#findInactiveExecutionsByProcessInstanceId(String)`

Both finders below are read-your-own-write dependent: ParallelGatewayActivityBehavior (and
anything else that does the same join-counting pattern, e.g. Inclusive Gateway) calls
execution.inactivate() -- an in-memory field set only, see ProcessSession's class comment --
and then immediately queries by that same is_active flag, in the same command, expecting to
see it. flush() here is what makes that write visible to this SELECT before it runs; without
it the query still sees whatever is_active was at the start of the command, so a Parallel
Gateway join count never reaches its target and the gateway waits forever with no error.
Confirmed live: this was a real, reproducible hang, not a hypothetical.

## ExternalWorkerJobDataManagerImpl

### `ExternalWorkerJobDataManagerImpl`

Backs external worker jobs (ACT_RU_EXTERNAL_JOB) with job_kind = 'EXTERNAL_WORKER' rows in
process_job. Nothing in this app uses external worker tasks today -- built for zero-MyBatis
completeness (the workflow persistence layer), acquire/expire shape is real (same as
JobDataManagerImpl), the worker-specific finder surface is stubbed.
java.util.Date is unavoidable here: overrides Flowable's own Date-based entity API.

## HistoryJobDataManagerImpl

### `HistoryJobDataManagerImpl`

Backs history jobs (ACT_RU_HISTORY_JOB) with job_kind = 'HISTORY' rows in process_job. Standalone
rather than extending AbstractJobDataManager -- HistoryJobEntity doesn't extend
AbstractRuntimeJobEntity at all (no execution/process-instance/due-date fields, since a history
job isn't tied to one execution the way a runtime job is), so it doesn't share that base class's
field surface. Async history is never enabled (see ProcessEngineConfig), so this is unreachable
in practice today -- built for zero-MyBatis completeness, not because anything currently
creates a history job.
java.util.Date is unavoidable here: overrides Flowable's own Date-based entity API.

## IdentityLinkDataManagerImpl

### `IdentityLinkDataManagerImpl`

Backs candidate/assignee/participant identity links with our own process_task_identitylink
table -- the same JdbcClient-backed pattern as every other custom DataManager in this package.
Task-scoped links (type "candidate", "assignee") and process-instance-scoped links (type
"participant", written whenever a user claims/completes a task -- confirmed empirically, not
something this app deliberately uses) share the same table and DataManager, mirroring how
Flowable's own IdentityLinkEntity itself carries both a taskId and a processInstanceId field
and leaves whichever doesn't apply null. Only what this app actually reads back is implemented
for real (findIdentityLinksByTaskId, findIdentityLinkByTaskUserGroupAndType,
deleteIdentityLinksByTaskId, deleteIdentityLinksByProcessInstanceId, base CRUD); scope/process-
definition-level variants stub to empty/no-op, matching TaskDataManagerImpl's own precedent --
this app has no CMMN usage or process-definition-level candidate tracking.

## JobDataManagerImpl

### `JobDataManagerImpl`

Backs Flowable's "due, waiting to be claimed" job (ACT_RU_JOB) with job_kind = 'JOB' rows in
process_job. Claim safety needs no bespoke logic: AcquireJobsCmd just loads via
findJobsToExecute, mutates lockOwner/
lockExpirationTime in memory, and lets the normal flush-time update() do the revision-checked
write -- that already works correctly via AbstractJobDataManager's cache/registerFlush pattern.
The async executor is never activated (see ProcessEngineConfig), so findJobsToExecute has no
caller today -- still implemented for real, since a future timer-start-event's job row needs
somewhere correct to land the moment it's inserted, independent of whether anything ever polls it.
java.util.Date is unavoidable here: overrides Flowable's own Date-based entity API.

## ModelDataManagerImpl

### `ModelDataManagerImpl`

Discovered live, not anticipated (the workflow persistence layer): earlier bytecode
analysis classified Model as genuinely unreachable, gated behind the modeler-application flags
this app never sets -- true for every Model CRUD path, but not for deployment deletion.
DeploymentEntityManagerImpl.deleteDeployment() unconditionally calls updateRelatedModels(), which
queries ModelQuery.list() regardless of whether modeling is enabled, exactly like
BpmnDeployer.createLocalizationValues()'s unconditional ACT_PROCDEF_INFO lookup turned out to be.
Without this, the very first repositoryService.deleteDeployment() call hard-fails on
ACT_RE_MODEL not existing. Nothing in this app ever creates a Model (confirmed via repo-wide grep,
same as the event registry/IDM), so every write path here is unreachable in practice -- this
exists purely to answer "no models" correctly for the one read path that's actually load-bearing.

## ProcessDefinitionDataManagerImpl

### `ProcessDefinitionDataManagerImpl#findProcessDefinitionsByQueryCriteria(ProcessDefinitionQueryImpl)`

Supports the filters an admin "list deployed process definitions" screen actually needs
(id/ids, deploymentId, key/keyLike, name/nameLike, version comparisons, latest-per-key) --
not full RepositoryService query-criteria parity. Category and tenant filters are silently
ignored: nothing in this app sets a category or a non-null tenant on a process definition, so
there's no case where honoring them would currently change the result.

### `ProcessDefinitionDataManagerImpl#ORDER_BY_COLUMN_ALIASES`

Translates Flowable's own RES.<COLUMN>_ aliases (query.getOrderBy(), e.g. "order by RES.VERSION_
asc") into this table's actual column names. id ASC is always appended as a final tiebreaker --
two rows that tie on the requested column (or no ordering was requested at all) still need a
fully deterministic order; relying on "whatever order the database happens to return with no
ORDER BY at all" is undefined per the SQL standard, which was the actual cause of a real CI
flake here: two definitions deployed back-to-back came back in a different physical scan order
than they did locally, with no ORDER BY clause ever reaching the database to prevent it.

## ProcessDefinitionInfoDataManagerImpl

### `ProcessDefinitionInfoDataManagerImpl`

Backs process-definition "info cache" overrides (ACT_PROCDEF_INFO) with our own
process_definition_info table -- discovered live (the workflow persistence layer):
BpmnDeployer.createLocalizationValues() looks this up unconditionally on every deploy, not gated
behind isEnableProcessDefinitionInfoCache() the way earlier analysis assumed. Nothing in this app
ever creates an override, so this stays empty in practice -- it just needs to correctly answer
"no override for this process definition" (null), which findById()/the sole finder both do.

## ProcessEngineConfig

### `ProcessEngineConfig`

Zero-MyBatis: every Flowable entity this engine can actually touch during normal execution --
deployments/resources/process-definitions/executions/activity-instances/variables/tasks/
task-identity-links/jobs/event-subscriptions -- flows entirely through our own JDBC-backed
DataManagers and process_* tables (see the persistence sub-package), never Flowable's
MyBatis-managed ACT_*/FLW_* tables. IDM and the Event Registry are disabled outright rather
than given custom persistence. History stays off -- nothing reads/writes it, so its tables
simply never get created (see the schema-management override below).

### `ProcessEngineConfig#processEngineConfiguration(DataSource, PlatformTransactionManager, ApplicationContext, JdbcClient, TaskEventListener, ProcessRunAsUserListener, ProcessSessionFactory, SpringDmnEngineConfigurator, ProcessScriptProperties)`
At `config.setSchemaManagementCmd(commandContext -> null);`

Suppress Flowable's own schema management entirely, rather than DB_SCHEMA_UPDATE_FALSE --
that value still issues a real SELECT against ACT_GE_PROPERTY for a version check and
hard-fails since that table will never exist. setSchemaManagementCmd pre-set to a literal
no-op is the actual extension point (AbstractEngineConfiguration.initSchemaManagementCommand()
only builds Flowable's own SchemaOperationsEngineBuild if this field is still null), so no
ACT_*/FLW_* table gets created at all -- V1_0_0_1__baseline.sql owns process_* table DDL
entirely independently.

### `ProcessEngineConfig#processEngineConfiguration(DataSource, PlatformTransactionManager, ApplicationContext, JdbcClient, TaskEventListener, ProcessRunAsUserListener, ProcessSessionFactory, SpringDmnEngineConfigurator, ProcessScriptProperties)`
At `config.setAsyncExecutorActivate(true);`

Activated -- the plain default form (a node polls, claims, and executes its own due jobs), not yet the
acquisition-disabled/targeted-push scheme that section designs for real multi-node routing.
Correct for today's single-node deployment; needs that follow-on work, not just re-enabling,
before this is trusted for genuine multi-node -- see this session's addition to that section
for exactly what's verified vs. still open about the custom Job DataManagers' claim safety.

### `ProcessEngineConfig#processEngineConfiguration(DataSource, PlatformTransactionManager, ApplicationContext, JdbcClient, TaskEventListener, ProcessRunAsUserListener, ProcessSessionFactory, SpringDmnEngineConfigurator, ProcessScriptProperties)`
At `config.addVariableServiceConfigurator(new VariableServiceConfigurator());`

VariableServiceConfiguration/TaskServiceConfiguration/IdentityLinkServiceConfiguration
are shared cross-engine infrastructure that gets rebuilt from scratch during
buildEngine() -- pre-setting a custom instance on any of them directly would be silently
overwritten, so each DataManager is installed via the beforeInit() hook instead (see
VariableServiceConfigurator for why). With Task and IdentityLink both on their own
process_task/process_task_identitylink tables, nothing in this app ever writes a real row
into Flowable's native ACT_RU_TASK/ACT_RU_IDENTITYLINK/ACT_RU_EXECUTION/ACT_RE_PROCDEF --
no more shadow rows, no more deferred-constraint workaround.

## ProcessSession

### `ProcessSession`

Replaces MyBatis's DbSqlSession as Flowable's low-level persistence unit-of-work. Writes
immediately via JdbcClient rather than batching/deferring to flush() -- JdbcClient already
participates in the ambient Spring-managed transaction via the shared DataSource, so there's
no connection or transaction lifecycle to manage here beyond exposing the client itself.

Also holds a per-command entity cache, keyed by (entity type, id). This turned out to be load-
bearing, not an optimization: Flowable's engine calls findById() repeatedly for the same
execution/variable within a single command and expects the *same* Java object back each time --
it mutates that object in place (activity position, ended flag, etc.) and only later calls
update()/delete() on it, relying on object identity to know which in-flight entity it's talking
about. Without this cache, each findById() mapped a fresh row into a fresh object, so mutations
made via one lookup were invisible to the next -- the process would silently lose all
intermediate state and only "complete" by the accident of whichever object happened to still be
held at delete() time.

flush() is NOT actually a no-op in practice (see registerFlush below) -- a lot of Flowable's own
engine code mutates an already-cached entity's fields directly (e.g. moving an execution's
activityId/currentFlowElement as the token advances) without ever calling the DataManager's
update() again itself; it relies on the default DbSqlSession noticing the entity is dirty and
re-persisting it at flush() time. Every command that stayed entirely synchronous (no User Task,
nothing pausing mid-process) happened to reach a state where the explicit update()/delete() calls
that DID occur were sufficient, so this gap stayed invisible until a real wait state was added.

### `ProcessSession#cache(Class, String, T)`

Every DataManager's update(entity) calls this right after a successful write, same as
registerFlush()'s two callers (insert() and the cacheOrMap()-style finders). That makes this
the right place to re-baseline a flush snapshot too: if this id already has a flush
registered -- meaning it was found earlier in this same command, before this write -- that
snapshot is now stale. Left alone, flush() at command-end would still see "current state !=
original find-time snapshot" and rerun the registered writeBack, silently re-applying the
same update() a second time and over-incrementing the revision column (observed live: an
explicit update() following a same-command findById() bumped revision by 2 instead of 1).
Re-snapshotting here to the just-written state means flush() only fires for mutations that
happen *after* the last real write, which is what "dirty since last persisted" should mean.

### `ProcessSession#evictAll(Class, Collection)`

Bulk-delete methods (e.g. deleteActivityInstancesByProcessInstanceId) issue a single DELETE
for every row matching some criteria, bypassing the per-id delete()+evict() path entirely.
Without this, a row that was found and mutated in-memory earlier in the same command (e.g. an
activity instance being marked ended) but bulk-deleted later still has a pending flush
callback -- flush() then tries to UPDATE a row that's already gone, either silently losing
the write or (for revision-checked managers) throwing a false "optimistic lock" error, since
0 rows affected looks identical to a real concurrent update. Callers must evict every id a
bulk delete is about to remove before issuing the DELETE.

### `ProcessSession#registerFlush(Class, String, Entity, Runnable)`

Re-runs `writeBack` (typically the owning DataManager's own update(entity)) at flush() time,
using whatever the entity's current in-memory field values are then -- not just whatever
they were when this was registered. See the class comment for why this exists. `entity` must
be the same object flush() will re-read state from -- flush() only actually calls `writeBack`
if its persistent state has changed since this registration, or since the last write-back
(see flush() and cache()'s own snapshot-refresh).

### `ProcessSession#flush()`

Now that update() does a real revision-checked write (Section 6), unconditionally re-running
writeBack for every cached entity -- including ones that were only ever read -- would bump
revisions and create lock contention between commands that never actually conflicted. Only
entities whose persistent state actually changed since they were first seen this command are
written back; the rest are skipped entirely.

## PropertyDataManagerImpl

### `PropertyDataManagerImpl`

Backs Flowable's generic config-property bookkeeping (ACT_GE_PROPERTY) with our own
process_property table -- discovered live: ValidateExecutionRelatedEntityCountCfgCmd looks up
"cfg.execution-related-entities-count" unconditionally during every buildEngine() call, entirely
independent of schema management or the id generator. A PropertyEntity's own id *is* its name --
PropertyEntityImpl.setId() throws ("only provided id generation allowed for properties"),
getId() just returns the name field -- so this never calls assignIdIfMissing() the way every
other DataManager here does; entity.getId() (== entity.getName()) is always already set by the
caller before insert().

## TaskDataManagerImpl

### `TaskDataManagerImpl`

Backs org.flowable.task.api.Task with our own process_task table -- the same JdbcClient-backed
pattern as every other custom DataManager in this package (see ExecutionDataManagerImpl). Covers
exactly what TaskAdminController's queries need (see whereClause()); everything this app doesn't
exercise (CMMN scope finders, native queries, parent-task queries, tenant/entity-count
bookkeeping) stubs to empty/no-op, matching ProcessDefinitionDataManagerImpl's own precedent.

### `TaskDataManagerImpl#whereClause(TaskQueryImpl, StringBuilder)`

Covers exactly what TaskAdminController's queries need: a plain taskId() lookup (claim's
re-query), and assignee/candidateUser/candidateGroupIn -- the latter two check
process_task_identitylink via EXISTS, since candidates aren't columns on the task itself.
Flowable's .or()...endOr() surfaces as getOrQueryObjects(): every sub-query in that list gets
its own applicable conditions ANDed together, and the sub-queries themselves are ORed as one
parenthesized group alongside whatever top-level (AND) conditions are also present -- robust
to however Flowable happens to bucket individual .taskXxx() calls within the or() block,
rather than assuming exactly one field per sub-object.

### `TaskDataManagerImpl#whereClause(TaskQueryImpl, StringBuilder)`
At `List<TaskQueryImpl> orObjects = query.getOrQueryObjects();`

Confirmed empirically (not assumed): Flowable's .or()...endOr() puts every chained
.taskAssignee()/.taskCandidateUser()/.taskCandidateGroupIn() call onto a *single* shared
sub-query object, not one object per call -- so every field found across every sub-object
in this list is one alternative in the same flat OR group, never ANDed with siblings on
the same object. (An earlier version of this method ANDed same-object fields together,
which silently turned "assignee OR candidateUser OR candidateGroup" into "assignee AND
candidateUser AND candidateGroup" -- nothing ever matched all three at once, so every
non-admin task query returned empty.)

## VariableInstanceDataManagerImpl

### `VariableInstanceDataManagerImpl`

Backs runtime process variables with our own process_variable table. Only the plain-value
columns this proof's variables actually use (text/long/double, matching String/Integer/etc.)
are covered -- ByteArrayRef-backed types (serialized objects) aren't persisted here yet.
Native-query variants and task/CMMN-scope deletes are stubbed -- the trivial process has no
user tasks and isn't a CMMN case, and nothing in this app issues a native variable query.
findVariablesInstancesByQuery/findVariablesInstanceByQuery (the InternalVariableInstanceQuery
path) are NOT stubbed, despite looking like the same kind of "unused query API" -- discovered
live (2026-07) that this is exactly what ExecutionEntityImpl.loadVariableInstances() and
getSpecificVariable() call to reload an execution's variables any time they're not already in
the current command's in-memory cache, which includes every async continuation (a timer firing,
an async job resuming) -- not just genuine ad-hoc queries. Leaving this stubbed silently made
every process variable invisible to a script task running after any wait state.

### `VariableInstanceDataManagerImpl#findVariablesInstancesByQuery(InternalVariableInstanceQueryImpl)`
At `return candidates.stream().filter(entity -> query.isRetained(entity, query)).toList();`

task_id/scope_id/sub_scope_id/scope_type have no columns in process_variable, so a
loaded entity never has them set -- query.isRetained() (Flowable's own predicate for
this exact query object, already trusted by its in-memory cache-matching path) still
applies those criteria correctly against that always-null shape: a query that requires
a specific taskId/scopeId correctly excludes everything, one that requires
withoutTaskId()/withoutSubScopeId() correctly keeps everything. No bespoke SQL needed
for task/CMMN-scope support this app doesn't use.

## VariableServiceConfigurator

### `VariableServiceConfigurator`

VariableServiceConfiguration is shared infrastructure (used by BPMN/CMMN/DMN alike) that
ProcessEngineConfigurationImpl always recreates from scratch during buildEngine() -- pre-setting
a custom instance on the engine config beforehand gets silently overwritten. beforeInit() is the
officially supported hook that runs before VariableServiceConfiguration.initDataManagers() (which
only creates its default MyBatis-backed manager if the field is still null), so setting our
custom one here is what actually sticks.

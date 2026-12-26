# org.ntrloc.graph.process.task (tests)

Comments moved out of this package's code: the originals of what was cut or reworded there, and pointers into the
design documents. See [the concordance README](../../../../../README.md).

## TaskAdminControllerIntegrationTest

### `TaskAdminControllerIntegrationTest`

Covers TaskAdminController's task listing/claim/complete and process-group listing endpoints.
Reuses ProcessTestDomainInitializer's
deployed helloWorld process (its own "reviewGreeting" user task, candidateGroups="reviewers") --
same precedent as ProcessEngineIntegrationTest.userTaskClaimAndCompleteAdvancesProcessToCompletion.
Every non-admin check below uses a freshly created, UUID-suffixed throwaway user rather than
the standing alice/bob/carol fixture, since this class also needs "reviewers" process-group
membership (a distinct concept from security_group -- see ProcessGroupStore's own comment)
and doesn't want to risk perturbing another test class's assumptions about those three.

### `TaskAdminControllerIntegrationTest#startProcessAndGetReviewTask()`

Filters by process instance in memory, not via .processInstanceId(instance.getId()) on the
query itself: TaskDataManagerImpl's whereClause() doesn't support that filter (only
taskId/assignee/candidateUser/candidateGroups -- see that class's own test coverage notes),
so it would silently be ignored and return every unclaimed "reviewers"-candidate task left
over from other tests sharing this singleton container, not just this one.

### `TaskAdminControllerIntegrationTest#completeTask(String)`

Every test that starts a process instance must reach this by its end: the reviewGreeting
task it creates is a *candidate-group* task with no per-instance scoping in our own query
layer (see startProcessAndGetReviewTask's own comment), so an uncompleted one doesn't just
linger harmlessly -- it becomes a second "reviewers"-candidate row that breaks any other
test class's own .singleResult()/.taskCandidateGroup() call relying on there being exactly
one (confirmed live: this broke ProcessEngineIntegrationTest's two such assertions the first
time a test here left one behind).

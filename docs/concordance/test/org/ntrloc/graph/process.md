# org.ntrloc.graph.process (tests)

Comments moved out of this package's code: the originals of what was cut or reworded there, and pointers into the
design documents. See [the concordance README](../../../../README.md).

## HelloWorldDelegate

### `HelloWorldDelegate`

Deliberately trivial -- proves a service task can resolve and execute a Spring-managed
delegate bean (via delegateExpression, not flowable:class reflection), which is the mechanism
real service tasks will need in order to call back into ItemReadService later. @ProcessAccessible
is required here now, not optional -- ProcessAccessibleBeansMap closes ${...} resolution to
only annotated beans, so this delegate stopped resolving the moment that landed (caught live: it
broke this test-only process's own ProcessEngineIntegrationTest coverage, exactly as intended).

## ProcessAdminControllerIntegrationTest

### `ProcessAdminControllerIntegrationTest#startProcessInstance_runsTheProcessAndReturnsItsInstanceView()`
At `var task = taskService.createTaskQuery().taskCandidateGroup("reviewers").list().stream()`

The instance this leaves paused at "reviewGreeting" must be completed before this test
ends: an uncompleted candidate-group task here breaks other test classes' own
.taskCandidateGroup()/.singleResult() assumptions (confirmed live -- see
TaskAdminControllerIntegrationTest.completeTask's own comment for the full story).
Filtered by processInstanceId in memory, not on the query itself, for the same reason
as that class's startProcessAndGetReviewTask(): TaskDataManagerImpl's whereClause()
doesn't support that filter.

## ProcessTestDomainInitializer

### `ProcessTestDomainInitializer`

This module's own generic examples (hello-world.bpmn20.xml, approval-decision.dmn) are test-only
seed content -- ProcessEngineIntegrationTest/ProcessAdminControllerIntegrationTest need them
deployed, but no production runtime should ship them. Same self-triggering pattern as any other
DomainInitializer implementation (see that interface's class comment for why ApplicationRunner,
not @PostConstruct) -- this is the test-scope equivalent of CoordinatorTestDomainInitializer,
just for the process/DMN partition instead of the schema partition.

## ProcessToolsIntegrationTest

### `ProcessToolsIntegrationTest`

Proves the whole MCP-tool-dispatch path for this tool, end to end -- same motivation as
ProjectionToolsIntegrationTest and SchemaToolsIntegrationTest (see their own comments);
zero tests existed for any of the four MCP tool services before Part C/D of
docs/ntrloc-principal-enforcement-plan.md. Covers only the floor Part D actually added
(reject an unresolvable caller) via listProcesses, one representative method -- not the
separate, still-open gap (task operations bypassing ntrloc's own category/permission system
entirely) that ProcessTools's own class comment flags as deliberately out of scope here.

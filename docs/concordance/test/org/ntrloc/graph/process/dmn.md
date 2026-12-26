# org.ntrloc.graph.process.dmn (tests)

Comments moved out of this package's code: the originals of what was cut or reworded there, and pointers into the
design documents. See [the concordance README](../../../../../README.md).

## DecisionAdminControllerIntegrationTest

### `DecisionAdminControllerIntegrationTest`

Mirrors ProcessAdminControllerIntegrationTest exactly, DMN-side (same relationship as the
controllers themselves -- see DecisionAdminController's own class comment). Reuses
ProcessTestDomainInitializer's deployed "approvalDecision" decision table for the listing/XML
fetch tests; deployNewVersion tests use their own dedicated key, never "approvalDecision",
for the same reason ProcessAdminControllerIntegrationTest's TEST_KEY isn't "helloWorld" -- this
shared test database also backs other decision-deployment assertions elsewhere in the suite.

## DecisionDataManagerImplIntegrationTest

### `DecisionDataManagerImplIntegrationTest`

Covers DecisionDataManagerImpl's CRUD/finder logic directly (same style as
JobDataManagerImplIntegrationTest -- run inside a Flowable command via
ManagementService.executeCommand(), which ProcessSession resolves correctly regardless of
whether the process or DMN engine started the command, see AbstractDecisionDataManager's own
comment), plus findDecisionsByQueryCriteria/findDecisionCountByQueryCriteria via the real
DmnRepositoryService query DSL rather than constructing DecisionQueryImpl by hand -- that's the
actual production entry point for those two methods (DmnDecisionQuery.list()/.count()), and it
runs its own command internally so no executeCommand() wrapping is needed for those tests.

decision_definition is a shared table with no per-row tenant/category column to scope by (unlike
the register partition's item-property framework), so every test below gives its own rows a
randomly-generated key/name/deploymentId and filters on that -- never a shared literal value --
to stay isolated from whatever other test methods have left in the same singleton Postgres
container (see AbstractIntegrationTest's own comment on why the container isn't per-class).

## DecisionResourceDataManagerImplIntegrationTest

### `DecisionResourceDataManagerImplIntegrationTest`

Covers DecisionResourceDataManagerImpl's CRUD/finder logic directly, same style as
DecisionDataManagerImplIntegrationTest (this class's own comment: "mirrors
ResourceDataManagerImpl on the process-engine side exactly"). decision_resource is a shared
table, so every test gives its own rows a UUID-suffixed deploymentId/name and filters on that,
never a shared literal.

## HistoricDecisionExecutionDataManagerImplIntegrationTest

### `HistoricDecisionExecutionDataManagerImplIntegrationTest`

Covers HistoricDecisionExecutionDataManagerImpl's CRUD, same style as
JobDataManagerImplIntegrationTest -- run inside a Flowable command via
ManagementService.executeCommand(). Every DMN Task evaluation writes one of these rows for real
(see the class's own comment), but this test manufactures rows directly through the
DataManager rather than by evaluating a real decision table, for the same reason
DecisionDataManagerImplIntegrationTest does: it's the DataManager's own CRUD/finder logic under
test here, not the DMN engine's audit-trail wiring.

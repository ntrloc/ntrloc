# org.ntrloc.graph.process.dmn

Comments moved out of this package's code: the originals of what was cut or reworded there, and pointers into the
design documents. See [the concordance README](../../../../README.md).

## AbstractDecisionDataManager

### `AbstractDecisionDataManager`

DMN-side counterpart of AbstractProcessDataManager -- deliberately duplicated (not imported)
since the original is package-private in a different package. Reuses ProcessSession/
ProcessSessionFactory as-is: Session/SessionFactory are shared Flowable base types with no
process-engine-specific state, and the same ProcessSessionFactory instance is registered on
both the process engine and the DMN engine (see DmnEngineConfig) -- Context.getCommandContext()
resolves to whichever engine's command is currently running, and that command's own
ProcessSession is what's returned here regardless of which engine started it.

## DecisionAdminController

### `DecisionAdminController#createDecision(String, String)`

First-ever save of a brand-new decision table (see ntrloc-decision-table-editor.js's own
comment on why this is a separate endpoint from deployNewVersion below, not just that one
called with whatever key the client happened to propose). candidateKey is usually a random
guess from the admin-ui's own short-id.js, occasionally something the admin typed
themselves -- either way, this is the one place actual uniqueness is enforced: a "new"
decision table always means "creation," never "add a version to something that already
exists," so a candidate that turns out to collide with an existing key gets silently
replaced with a fresh one (all its occurrences swapped in the XML, since dmn-io.js's own
serializeDrd interpolates the same key string into every id attribute the DRD needs) rather
than being deployed as an unintended new version of an unrelated decision table. The
response's key tells the caller what was actually used, so it can update its own display if
this ever differs from what it sent.

### `DecisionAdminController#deployNewVersion(String, String)`

Same "always a brand-new deployment, Flowable assigns the next version by key" behavior as
ProcessAdminController.deployNewVersion, and the same broad RuntimeException catch -- DMN
XML parse failures surface as org.flowable.dmn.xml.exceptions.DmnXMLException (a
RuntimeException, not necessarily a FlowableException), so a specific catch type would risk
missing some failure modes. Only ever called for a key that's already established (see
createDecision above for a brand-new one) -- an existing key here always means "add a
version," which is exactly what should happen, uniqueness not being a concern for it.

## DecisionDataManagerImpl

### `DecisionDataManagerImpl`

Backs org.flowable.dmn.api.DmnDecision (a decision/decision-table definition) with our own
decision_definition table, mirroring ProcessDefinitionDataManagerImpl's column-naming
convention (process_key -> decision_key) and whereClause() conditions-builder subset -- but
update() is a plain unconditional UPDATE, not revision-checked: unlike ProcessDefinitionEntity,
DecisionEntity does not implement Flowable's HasRevision (verified via javap), so there's no
optimistic-locking column to back. decisionType is intentionally not persisted: verified
via source inspection of flowable-dmn-engine that DmnParse sets it at parse time but nothing in
the engine's own evaluation path (ExecuteDecisionBuilder and friends) ever reads it back --
dispatch is driven by the parsed/cached DMN model, not this column. Tenant/category filters are
likewise ignored, same reasoning as the process-engine side: nothing in this app sets either.

## DecisionDeploymentDataManagerImpl

### `DecisionDeploymentDataManagerImpl`

Backs org.flowable.dmn.api.DmnDeployment with our own decision_deployment table. Query-
criteria/native-query finder methods are stubbed with empty results -- nothing in this app lists
DMN deployments directly, matching DeploymentDataManagerImpl's same stubbing for the process
engine side.
java.util.Date is unavoidable here: overrides Flowable's own Date-based entity API.

## DmnEngineConfig

### `DmnEngineConfig`

Zero-MyBatis DMN engine wiring, mirroring ProcessEngineConfig's own conventions. Registered as
a configurator on the process engine (see ProcessEngineConfig.processEngineConfiguration) --
SpringDmnEngineConfigurator.configure() auto-shares the process engine's datasource/transaction-
manager/beans map (initialiseCommonProperties, verified via source), so none of that is set
here. Reuses ProcessSessionFactory as-is: Session/SessionFactory are shared Flowable base types
with no engine-specific state (verified directly against ProcessSessionFactory.java), so the
same instance registered on both engines resolves correctly per-command regardless of which
engine's CommandContext is current.

## HistoricDecisionExecutionDataManagerImpl

### `HistoricDecisionExecutionDataManagerImpl`

Backs the audit-trail row DmnActivityBehavior.executeWithAuditTrail() writes on every decision
evaluation with our own decision_historic_execution table. insert()/findById() must be real --
this is unconditionally written by every live DMN Task evaluation, not optional cleanup -- but
nothing in this app's admin UI surfaces this history yet, so query-criteria/native-query finders
are stubbed empty, matching this package's convention for not-yet-exercised query surfaces.
java.util.Date is unavoidable here: overrides Flowable's own Date-based entity API.

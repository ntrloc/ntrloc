# org.ntrloc.graph.process

Comments moved out of this package's code: the originals of what was cut or reworded there, and pointers into the
design documents. See [the concordance README](../../../README.md).

## FlowableRefusals

### `FlowableRefusals`

References: docs/ntrloc-error-pages-and-tracing.md

## ProcessAccessibleBeansMap

### `ProcessAccessibleBeansMap`

Replaces Flowable's own default beans map: SpringProcessEngineConfiguration.initBeans() only
builds its SpringBeanFactoryProxyMap -- get(key) is a bare beanFactory.getBean((String) key),
exposing the *entire* ApplicationContext by bean name to every ${...} in a script task or
delegateExpression -- if config.beans is still null when buildEngine() runs (confirmed against
that class's source directly). ProcessEngineConfig pre-sets this instance instead, before
buildEngine() runs, the same "pre-setting sticks because the default is only built if the field
is still null" pattern already used there for the DataManagers. SpringDmnEngineConfigurator
auto-shares whatever beans map the process engine ends up with (DmnEngineConfig's own comment),
so this closes off DMN expression resolution too, with no separate wiring there.

Built once at startup from getBeansWithAnnotation(), not resolved live per lookup -- a process
script's ${x} either resolves to a bean explicitly marked @ProcessAccessible or it doesn't
resolve at all, the same "not found" outcome EL already gives for a genuinely nonexistent name.
A real, unannotated bean therefore fails to resolve exactly like a typo would, rather than with
some distinct "access denied" error -- deliberately: this is a closed-by-default allowlist, not
a permission check surfacing which beans exist but are off-limits.

Copied into a real Map<Object, Object> up front (rather than wrapping the Map<String, Object>
getBeansWithAnnotation() returns) so every Map method below is a plain delegation -- wrapping
the narrower-keyed map directly would need per-method key/entry conversions to satisfy
Map<Object, Object>'s generic signature (Set<Object> is not a supertype of Set<String>).

## ProcessAdminController

### `ProcessAdminController#createDefinition(String, String)`

First-ever save of a brand-new process (mirrors DecisionAdminController.createDecision --
see its own comment for the full reasoning). candidateKey is usually a random guess from
the admin-ui's own short-id.js, occasionally something the admin typed themselves; either
way "new" always means creation, never "add a version to something that already exists," so
a candidate colliding with an existing process key gets silently replaced with a fresh one
(swapped everywhere it appears in the XML) rather than deployed as an unintended version of
an unrelated process. The response's key tells the caller what was actually used.

### `ProcessAdminController#deployNewVersion(String, String)`

Flowable deployments are immutable and versioned: this always creates a brand-new
deployment (never overwrites one in place). Flowable auto-detects that the deployed BPMN
reuses an existing process key and assigns the next version number itself -- see
ProcessDefinitionDataManagerImpl.findLatestProcessDefinitionByKey(). Only ever called for a
key that's already established (see createDefinition above for a brand-new one).

Broad RuntimeException catch is deliberate: BPMN parse failures during deploy() surface as
org.flowable.bpmn.exceptions.XMLException (a plain RuntimeException, not a
FlowableException), while other deploy-time validation failures use FlowableException --
both, and anything else deploy() might throw, should reach the client as a clean 400 with
the underlying message, not a bare 500.

### `ProcessAdminController#deleteDefinition(String)`

Deletes a process outright -- every deployed version of this key, not just the latest.
Hard-gated on "not in use": if any state machine's entry/exit process or transition process
still points at this key, the delete is refused with a 409 naming what references it, rather
than leaving a dangling reference behind (same contract as schema item-type / trait
deletion). cascade=true on deleteDeployment also drops any live process instances of the
key -- history is "none" (ProcessEngineConfig), so there's nothing historic to orphan.

### `ProcessAdminController#startProcessInstance(String, StartProcessRequest, Authentication)`

Same query-param id convention as getDefinitionXml above, for the same reason (a literal
colon in a path segment 404s). Runs the specific version the caller names, not just
whatever's latest -- the admin editor uses this to run exactly the version currently open.
history is "none" (ProcessEngineConfig), so there's no historic API to confirm completion
after the fact -- startProcessInstanceById runs the whole thing synchronously in this same
call (this example process has no wait states), and returns the very entity Flowable
updates in place as it runs, so isEnded() on it already reflects the final state.

### `ProcessAdminController#startProcessInstance(String, StartProcessRequest, Authentication)`
At `NtrlocPrincipal principal = principalResolver.resolve(authentication);`

Set after copying the caller-supplied map, not merged into it -- this always overwrites
whatever the caller sent under this key with the real authenticated principal, so
nothing reachable over the API can spoof "who ran this" by including their own
"principal" in the request body. Stored as a bare UUID string (security_user.id), not a
serialized principal object -- see InternalPrincipalResolver.byId's own comment: a process
instance that outlives this HTTP request should re-resolve the user's *current* state
later, not act on a snapshot cached at start time.

### `ProcessAdminController#missingRequiredVariables(String, Map)`

ioSpecification.dataInputRefs is Flowable's own already-flattened view of what the BPMN XML
spells as <inputSet><dataInputRefs>id</dataInputRefs></inputSet> -- an InputSet is a real,
separately-addressable element in the spec, but this parsed model collapses straight to a
List<String> of required DataSpec ids directly on IOSpecification itself (confirmed against
IOSpecification.java: no InputSet class exists in this model at all), matching this
codebase's one-inputSet-means-"the required ones" usage rather than the spec's fuller
multi-inputSet "alternative valid combinations" machinery. Presence-only: a required
variable's *value* isn't type-checked against its declared itemSubjectRef here -- the
declared type drives the admin UI's Run-dialog input widgets, not a server-side type gate.

## ProcessRunAsUserListener

### `ProcessRunAsUserListener`

Registered on SpringProcessEngineConfiguration (see ProcessEngineConfig) alongside
TaskEventListener -- same "engine calls onEvent() as things happen" mechanism, different event.

Closes a real gap: a timer/signal/message start event never goes through
ProcessAdminController.startProcessInstance, so nothing ever sets the "principal" variable a
script might need for itemReadService.project(...).

PROCESS_STARTED, not PROCESS_CREATED, is what makes this safe to layer on top of a real HTTP
caller without a race: confirmed by reading ProcessInstanceHelper directly --
PROCESS_CREATED fires *before* the caller-supplied variables map is applied to the new
instance, but PROCESS_STARTED fires after, so by the time this listener runs,
event.getVariables() already reflects whatever ProcessAdminController set (if this was an
HTTP-triggered run) -- checking for that first is what keeps a declared run-as-user from ever
overriding a real caller, no explicit "was this HTTP-triggered" tracking needed.

No implicit "system" user fallback if a process declares nothing -- prefer admins state
this explicitly, per process (in the process editor's Run As User field), over an engine-wide
default nobody chose.

### `ProcessRunAsUserListener#ProcessRunAsUserListener(RepositoryService, InternalPrincipalResolver)`

@Lazy on RepositoryService specifically: this bean is itself wired into
ProcessEngineConfig.processEngineConfiguration(...) (config.setEventListeners(...)) so its
constructor runs *during* that @Bean method -- but RepositoryService is
processEngine.getRepositoryService(), and ProcessEngine is built *from* the very
SpringProcessEngineConfiguration that method returns. A real circular dependency without
this: @Lazy defers resolving the actual RepositoryService bean behind a proxy until
onEvent() first uses it, by which point the whole engine is long since built.

## ProcessTools

### `ProcessTools#repositoryService`

Every method here now requires a real, resolvable principal (Part D) before doing
anything else, same floor as the other three MCP tool services -- but, same as
SchemaTools, that's as far as Part D goes: the resolved principal isn't used for
anything beyond existence-checking. These task operations still don't go through ntrloc's
own category/permission system at all (TaskAdminController's principal-based filtering needs
both an HttpServletRequest and an Authentication, resolved as controller-method
parameters, which an MCP tool call doesn't have) -- listTasks still returns every task
unfiltered, and claimTask/completeTask still take an explicit assignee/userId parameter
rather than inferring one from the resolved principal. That's a separate, still-open gap
(see docs/ntrloc-principal-enforcement-plan.md, Part D's own note on why it's deliberately
not folded into this pass), not something this change fixes.

## ShortIdGenerator

### `ShortIdGenerator`

Server-side counterpart to the admin-ui's own diagram-shared/short-id.js -- used only as a
fallback when a client-proposed key/process id (itself usually generated by that same JS
helper) turns out to already be taken, see DecisionAdminController.createDecision and
ProcessAdminController.createDefinition. Prefixed so the result is always a valid XML NCName
(can't start with a digit) wherever it ends up embedded as an id attribute -- not a security
token, just a short default for whoever doesn't want to type their own key.

## WorkflowReferenceScanner

### `WorkflowReferenceScanner`

"Is this process key still pointed at from somewhere in the schema?" -- the delete guard for
ProcessAdminController. A process key is stored as a plain string (not an FK), so nothing in the DB stops a definition being deleted out
from under a state machine; this scanner is what makes those deletes a hard "not in use" gate
instead, matching how schema item-type / trait deletion already works.

Read-only, and deliberately cross-partition (schema_* + authorization_*) via one JdbcClient:
this is a short reference lookup for a delete check, not domain logic that belongs to either
partition's repository.

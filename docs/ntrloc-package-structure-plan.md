# ntrloc — Package Structure Plan

> **DRAFT (2026-12-21, revised 2026-12-22 after review).** Steps 0–10 done 2026-12-22, each with a full build; not
> yet committed. Still open: §4. This settles where the domain graph's classes live, so that a person
> can find what they're looking for. It builds on `ntrloc-architecture-rationalization.md`, which settles what the
> components are and how they may depend on each other. This doc is only about where they sit.

---

## 1. Why

The core module (`domain-graph-starter`) has 756 classes in 53 packages, and it's hard to find things in it, even for
the people who wrote it. Three things cause that:

**Two ways of organizing at once.** Some packages are by what the system does (`graph/changeset`, `graph/mutation`,
`graph/projection`), others by how it's built (`graph/db/partition/*`, `graph/db/coordinator`). So one subject is
spread across several:

| Subject | Where it lives today |
|---|---|
| Access control | `graph/access` (the condition language, 76 classes), `graph/db/partition/authorization` (roles, grants, categories and their controllers, 40), parts of `graph/db/coordinator` (pipeline decisions), and draft copies in `graph/changeset` |
| Users and sign-in | `graph/security` (LDAP, OIDC, SAML, login), `graph/db/partition/security` (users, groups, tokens, local accounts), `graph/principal`, and group drafts in `graph/changeset` |
| Items | `graph/db` (`ItemController`, `EntityReadService`, `EntityWriteService`), `graph/mutation`, `graph/projection`, `graph/db/partition/register`, `graph/db/coordinator` |
| Peering | `org.ntrloc.peering` and `org.ntrloc.graph.peering` |

`graph/changeset` repeats the subjects along yet another axis, the same way `graph/db/partition` does for storage:
`ChangesetRoleService`/`Store`/`Controller`, `ChangesetCategoryService`/`Store`, `ChangesetPipelineService`/`Store`,
`ChangesetGroupStore` and others are each a draft copy of one subject.

**Names that need the internals.** Item storage (`register`), item history (`ledger`) and received history
(`journal`) sit side by side under `db/partition`, apart from the items and peering code they belong to, so a newcomer
has to know all three words to find them. "Partition" and "coordinator" tell a newcomer nothing, and `graph/db` holds
controllers.

**Uneven shape.** About 22 sibling packages directly under `graph`, while others are eight levels deep
(`graph/db/partition/schema/definition/view/admin`); some leaf packages are flat and large (`access` 76,
`changeset` 51, `schema/definition/mutation` 50). Very flat and very deep are both signs that the structure isn't
saying anything.

---

## 2. Principles

### 2.1 The package says which system; the module says which tier

`org.ntrloc.graph` is the domain graph. Its peers are other systems the graph works with, such as
`org.ntrloc.mediaprocessor`. Everything in `domain-graph-starter` is under `org.ntrloc.graph`, which brings in today's
three exceptions:

- **`org.ntrloc.peering`** (34 classes): how one domain graph lends to and receives from another. Each domain runs its
  own half, against its own data. It merges with `org.ntrloc.graph.peering` into one `graph.peering`.
- **`org.ntrloc.ui.hosting`** (8): serves a domain's admin UI and its extensions. Moves to `graph.ui`.
- **`org.ntrloc.telemetry`** (1): the graph's tracing, already set by `graph.telemetry.enabled`. Moves to
  `graph.runtime.telemetry`.

The module, not the package, draws the line between the open core and commercial parts. A commercial module that
extends the graph also uses `org.ntrloc.graph`. For example, the held-copies module (today `ntrloc-peering-copies`,
package `org.ntrloc.peering.copies`) becomes `org.ntrloc.graph.peering.copies`, next to the open peering code it
extends. Its own renaming waits until core is done.

A module outside core uses packages of its own, never one of core's: `org.ntrloc.graph.peering.copies`, not classes
in `org.ntrloc.graph.peering`. A package split across two jars blurs which module owns it, gives the outside module
core's package-private classes (which §2.2 and the principal's constructor rely on), and isn't allowed by the Java
module system. Each such module's tests check it with ArchUnit.

### 2.2 Subject first; the layer is in the class name

Packages are by subject: what a class is about. Layers (rationalization §2–3) show in the class name, not the package:

| Layer | Name | Rationalization |
|---|---|---|
| I/O | `…Controller`, `…Tools` (MCP) | §3 |
| Behavior | `…Service` | §2 rule 3 |
| Structure | `…Store`, with `…StoreReader` / `…StoreWriter` | §2 rules 2, 6, 7 |

The suffix marks a class that's a layer's entry point. Helpers inside a subject are named for what they do
(`ItemMutationApplier`, `RoleValidator`, `RegisterQueryExecutor`), and established names keep their terms
(`BinaryLinkRegister`, `ChangeLog`), as §2.5 does for `LedgerStore`.

A subject's controllers, services and stores sit in one package. There are no `controller` / `service` / `store`
packages, at the top or inside a subject:

- **A layer package would spread a subject over three trees again.** That's today's `db/partition` problem in another
  form.
- **One package lets the compiler enforce ownership.** A store used only by its own service can be package-private:
  `ChangesetRoleStore`, used only by `ChangesetRoleService` in `access.role`, holds that by construction, not by
  convention.

A subject too big for one package splits into **sub-subjects** (`access.role`, `access.category`), never into
layers. Shared types other subjects need (records, events, exceptions) stay public in the subject's package. A split
gives up package-private access between parent and child, so "only through its owner" across one is an ArchUnit rule
(§2.6): `BinaryStorageAdapter`, in `inventory.binary.storage` and public because other modules supply adapters, is
used only by `BinaryStore` (rationalization §5).

### 2.3 Configuration, and drafts with what they draft

A changeset is a set of configuration changes: today to access rules (roles, grants, groups and their memberships,
categories, category decisions); schema drafts are planned. A developer looking for changesets looks where the
configuration is, so `graph.configuration` holds both: the things being configured (`schema`, `access`) and the ways
of changing them and trying changes out (`changeset`, `sandbox`).

- **`configuration.changeset` is about changesets themselves**: what tells you about a changeset, not about a subject
  as a changeset would have it:
  - the changeset and its lifecycle;
  - which changeset is in effect for a request (`ChangesetScope`);
  - who may see and edit one;
  - conflicts with live, and live changes it hasn't acknowledged;
  - cloning, its own change log, and applying everything in order;
  - reports on the changeset as a whole (`ChangesetImpactService`: who gains or loses access, warnings, category
    moves);
  - applying, cloning and reporting call each draftable subject's own draft service (`ChangesetRoleService`,
    `ChangesetUserService`, …) directly. A common contract for draftable subjects is noted for later (§7).
- **A subject as a changeset would have it sits with the subject's live form.** The draft of roles is about roles, so
  `ChangesetRoleStore` sits next to `RoleStore` in `configuration.access.role`, and `ChangesetAccessService` (access
  as the changeset would have it, over live where it hasn't changed anything) next to `AccessService`. Group and
  membership drafts go with groups, and schema drafts, when built, with the schema. Remove a subject and its drafts
  go with it.
- **`configuration.sandbox` is a peer of `changeset`, not beneath it.** A sandbox is a place to work, with its own
  participants, laid over the live inventory. It may show the system as one changeset would make it, or none (live as
  it is). It's live data, never held in a changeset, and the dependency already runs its way: a changeset asks where
  it's attached through its own `ChangesetAttachments` interface, which the sandbox answers.
- **A sandbox's definition is not its behavior.** `configuration.sandbox` keeps two things:
  - **the definition**, which the code calls the sandbox registry: which sandboxes exist, who's invited, which
    changeset each shows, open or closed (`SandboxRecord`, `SandboxService`, `SandboxStore`, `SandboxController`,
    `SandboxChangesetAttachments`, `SandboxExceptionHandler`);
  - **the gate**: how a request comes to be in one (`SandboxScope`, `SandboxScopeResolver`, `SandboxWebConfig`). The
    resolver makes a scope only for an open sandbox the user may enter, so holding one is proof of access. It's the
    counterpart of `ChangesetScope`.

  The behavior is each subject as it is inside a sandbox, and that's the subject's own form under a different context,
  as a draft is under a changeset. `/api/sandbox/{id}/projection` is projection, so `SandboxProjectionController` sits
  in `inventory.item.projection`; likewise `SandboxSchemaController` with the schema, `SandboxAccessService` with access,
  and the sandbox's categories with categories. This also keeps `sandbox` from growing into a copy of every subject,
  which is what happened to today's `changeset` package.

  The cost is that someone wondering how projection works in a sandbox looks in `configuration.sandbox` first. The
  classes keep their `Sandbox…` prefix, and `configuration.sandbox`'s `package-info` lists where each subject's
  sandbox form lives.

**The test for any class:** what is it about? If a subject, it goes there, in whichever form: live, draft or sandbox.
Only what's about changesets themselves goes to `changeset`, and only a sandbox's definition and gate go to `sandbox`.

### 2.4 Shape

- At most **8 children** in any package. The top level has six areas, plus two shared packages that aren't areas,
  `sql` and `ui` (§3.1). The top level, `configuration.schema` and `runtime` are at the limit; in `runtime`,
  `telemetry` and `startup` (one class each) can fold into `runtime` itself to make room.
- At most **4 levels below `graph`** (`graph.configuration.access.lang.predicate`). Most subjects sit at two or three
  levels.
- Split only when a package gets big: consider it past about **30 classes**, if a sub-subject is visible in it. A
  vocabulary (one record per schema change, one predicate per test) can stay flat however long. A small subject is
  one package.

### 2.5 Names a person would recognize

A package's name says what it's for, in the terms people use for the system, not in terms of how it's built:

- `inventory`, the word the admin UI and the schema-evolution decisions already use for what a domain holds, not
  `content` (which would also clash with a binary's content, its bytes).
- Where a package is all about one established thing, it takes that thing's name: `inventory.item.ledger` holds the
  ledger and nothing else. Where the thing is one part of the package, the package says what the whole is for:
  `peering` holds the journal, and also the outbox, proxies, origins, refusals and the lent-schema guard.
- Class names keep their established, precise terms (`LedgerStore`, `RegisterQueryExecutor`, `JournalEntry`). The
  package says where they belong, and the class says what it is.
- **Projection and mutation** are the inventory's terms for the requests and the packages that handle them
  (`item.projection`, `item.mutation`, `binary.projection`), and a developer is expected to learn them. A kind's read
  side and write side as a whole are `…ReadService` and `…WriteService`.
- **Kinds named alike:** what items and binaries both have is named the same way, `ItemProjectionEngine` beside
  `BinaryProjectionEngine`, `ItemReadService` beside `BinaryReadService`.
- **Singular names:** `item`, `binary`, `role`, `changeset`, `process`, so no name has to be remembered as the
  exception.
- **Binaries, not files** (§5).

### 2.6 Enforced

The rationalization's rules are already enforced by ArchUnit (§2 rule 7), except one writing service per store, dropped
(2026-12-23): several writers of a store are fine. Package rules join them:

- nothing outside `org.ntrloc.graph` in the starter;
- no package named for a layer (`controller`, `service`, `store`, `repository`, `impl`);
- no more than 8 children in a package, and no more than 4 levels below `graph`;
- `sql` uses nothing else in the graph;
- a kind's root package (`inventory.item`, `inventory.binary`) doesn't use its own `projection` or `mutation`
  (§3.2), except `BinaryReadService`, which is binary space's interface over `binary.projection`;
- only `BinaryStore` uses a `BinaryStorageAdapter` (§2.2);
- only `SecretStore` uses `SecretCipher` (from step 6, §6.4).

`NtrlocPrincipal` needs no rule: its own package keeps its constructor package-private (§3.2).

**Draft/live isolation moves from packages to names.** Today it's enforced by package: nothing outside `changeset`
and `sandbox` depends on them, changesets don't know sandboxes, changeset code reaches the cluster only through
`ChangesetTopics`, and neither listens to events. Once drafts and sandbox forms sit with their subjects, "outside the
changeset package" no longer means "live". So these rules are re-expressed by class name before the first draft moves:

- a draft form is a `Changeset…` class, a sandbox form a `Sandbox…` class, and everything in `configuration.changeset`
  and `configuration.sandbox` is one or the other;
- "live" is every other class.

It fails safe: a draft class without its prefix counts as live, and its own references to changeset code fail the
build. Draft classes without the prefix are renamed as they move (`GroupReconciler` → `ChangesetGroupReconciler`).

**The existing rules are re-expressed as their classes move.** Several name today's packages (`serviceLayer()`,
`accessDoesNotDependOnSecurity`, `readsNeverDependOnWrites`), so each step rewrites the rules for what it moves. A
rule that matches nothing passes silently:

- ArchUnit already fails a rule whose `that()` matches no class (its default).
- It doesn't check the packages a rule forbids depending on. `dependOnClassesThat().resideInAPackage(...)` naming a
  package that has moved away still passes.

So the test asserts that every package a rule names exists.

---

## 3. Target

Under `org.ntrloc.graph`. Representative classes, not every one; `(draft)` marks a subject's changeset form, and
`(sandbox)` its form inside a sandbox.

```
org.ntrloc.graph
├── configuration
│   ├── schema
│   │   ├── type         SchemaController, SchemaAdminController, SchemaService, SchemaStore,
│   │   │                Item/Trait/Link/PropertyMutationApplier, SchemaMutationValidation, SchemaTools (MCP)
│   │   │                SandboxSchemaController                                           (sandbox)
│   │   ├── mutation     the schema mutation records (today schema/definition/mutation, 50)
│   │   ├── view         SchemaAdminViewBuilder, UserSchemaService; the views in view.admin and view.user
│   │   ├── list         ControlledListService, ControlledListStore, ControlledListMutationApplier
│   │   ├── state        state machine definitions: StateMutationApplier, Transitions, TransitionStore
│   │   ├── revision     structural and cardinality revisions, and the rules about them
│   │   ├── history      SchemaHistory, SchemaRestoreStore, RestoreMutationApplier, SchemaRemovals
│   │   └── binarytype   BinarySchemaService, BinarySchemaStore, BinaryTypeRegistrar, CoreBinaryTypes
│   ├── access           AccessService, AccessFacts, ChangesetAccessService                   (draft)
│   │   │                SandboxAccessService                                              (sandbox)
│   │   ├── role         RoleAdminController, RoleService, RoleStore, RoleCompiler, RoleValidator,
│   │   │                ChangesetRoleAdminController, ChangesetRoleService, ChangesetRoleStore (draft)
│   │   ├── grant        GrantsAdminController, GrantStore, CompiledGrant,
│   │   │                ChangesetGrantsAdminController                                     (draft)
│   │   ├── group        UserGroupAdminController, UserGroupStore, DefaultUserGroupInitializer,
│   │   │                ChangesetUserGroupsAdminController, ChangesetGroupStore, GroupReconciler,
│   │   │                ChangesetUserService, ChangesetGroupChange,
│   │   │                ChangesetMembershipChange                                          (draft)
│   │   ├── category     CategoryAdminController, CategoryStore, ManualCategoryAssignmentService,
│   │   │                CategoryRecalculations, CategoryRecalculationStore,
│   │   │                CategoryRecalculationController,
│   │   │                ChangesetCategoryAdminController, ChangesetCategoryService,
│   │   │                ChangesetCategoryStore                                             (draft)
│   │   │                SandboxCategories, SandboxCategoryStore, SandboxCategoryController (sandbox)
│   │   ├── pipeline     category decisions: CategoryDecisionPipelineAdminController, PipelineService,
│   │   │                PipelineRefIds, DefaultPipelineInitializer, CategoryDecisionPipelineStore;
│   │   │                deciding as an item is written: PipelineCategoryDecisionService,
│   │   │                PipelineReach, CategoryPathFinder, PrefetchedFacts;
│   │   │                evaluating a pipeline: PipelineEvaluator, WatchDerivation;
│   │   │                ChangesetPipelineAdminController, ChangesetPipelineService,
│   │   │                ChangesetPipelineStore                                             (draft)
│   │   └── lang         the language category decisions are written in: the pipeline's shapes (Pipeline,
│   │       │            Start, End, Route, Select, Filter, Gate, Add/Set/RemoveCategories, PipelineLayout)
│   │       │            and its conditions: Condition, ConditionGroup, SignalEvaluator, Quantity,
│   │       │            Context and its steps, ContextResolver, FactResolver, PredicateEvaluator, the operators
│   │       └── predicate   the predicates, one per value type and test (43)
│   ├── changeset        ChangesetController, ChangesetService, ChangesetStore, ChangesetRecord,
│   │                    ChangesetScope, ChangesetApplyService, ChangesetCloneService,
│   │                    ChangesetImpactService, ChangesetReconcileController, ChangesetChangeLog,
│   │                    ChangesetAttachments, LiveChange, LiveChangeAcknowledgementStore
│   ├── peering          the configuration of peers and what's lent to them: PeeringRelationshipStore and its
│   │                    Outbound/InboundRelationshipRecord, PeeringRelationshipService (the admin's decisions),
│   │                    PeeringLendingService (what's lent, what may be), PeerPrincipals, PeeringMaintenance,
│   │                    PeeringAdminController, PeeringAdminViews
│   ├── changelog        ChangeLog, ChangeEntries, ChangeLogRetention, ChangeLogRetentionController:
│   │                    the record of configuration changes, which changesets reconcile against
│   └── sandbox          the registry: SandboxController, SandboxService, SandboxStore, SandboxRecord,
│                        SandboxChangesetAttachments, SandboxExceptionHandler;
│                        the gate: SandboxScope, SandboxScopeResolver, SandboxWebConfig
├── security
│   ├── identity         IdentityProperties (graph.security.identity.*: local sign-in, auto-provisioning)
│   │   ├── user         UserAdminController, UserService, UserStore, UserAccessCache, AccountController,
│   │   │                PersonalAccessTokenController, PersonalAccessTokenService
│   │   ├── principal    NtrlocPrincipal and its resolvers: the user as they act right now
│   │   └── signin       LoginController, LocalAuthenticationProvider, LDAP/OIDC/SAML and their stores,
│   │                    ExternalUserProvisioner (accounts made on first sign-in)
│   ├── enforcement      SecurityConfig (with CSRF protection), MethodSecurityConfig: the gates every request
│   │                    and call passes;
│   │                    EnforcementProperties (graph.security.enforcement.open-paths)
│   └── secret           SecretStore (step 6, §6.4), SecretCipher (package-private), SecretProperties
│                        (graph.security.secret.key)
├── inventory
│   ├── lang             the filter language every projection, and transition guards, use: Predicate,
│   │                    And/Or/NotPredicate, PropertyExistence/PropertyValue/StateValuePredicate,
│   │                    Operator, PredicateEvaluator
│   ├── item             the register: RegisterStore, RegisterQueryExecutor, ExplicitProjection,
│   │   │                CollectionProjectionResult, WithheldItems, CategorySource; an item's links, to items
│   │   │                (LinkedItemsQuery) and to binaries (BinaryLinkRegister)
│   │   ├── projection   ItemReadService, ItemProjectionEngine, ProjectionController,
│   │   │   │            ItemBinaryContentController, ProjectionTools (MCP), the edit view's readers
│   │   │   │            SandboxProjectionController                                       (sandbox)
│   │   │   └── lang     what's asked and what comes back: the specs, facet filters, results, ItemEdit
│   │   ├── mutation     ItemWriteService, MutationController, ItemController, MutationRequestProcessor,
│   │   │   │            LedgerRegisterCoordinator, ItemDeleteCascadeExpander, running state machines
│   │   │   │            (entry, exit, transition) as steps of the mutation, MutationTools (MCP)
│   │   │   └── lang     what's sent, what each change came to, and the answers: requests, results, responses
│   │   ├── ledger       LedgerStore, LedgerPropertyHistoryController, LedgerPropertyHistoryService,
│   │   │                the ledger's entries, CategoryAttribution and its two sources
│   │   └── conformance  how the items stand against their type's revisions: InUse, ConformanceRegister,
│   │                    ConformanceAdminController, the promotions, open transitions' progress
│   │                    (TransitionProgress, TransitionSampler, TransitionAdminController)
│   └── binary           BinaryReadService, BinaryWriteService (binary space's interface; no rights applied),
│       │                BinaryController, BinaryStore, BinaryQueryExecutor, ExplicitBinaryProjection,
│       │                BinaryProjectionRecords; binaries' links to each other (BinaryLinkStore)
│       ├── projection   BinaryProjectionEngine, BinaryConditions, BinaryAssembly, BinaryProjectionSpec,
│       │                the Projected… records
│       └── storage      BinaryStorageAdapter and its implementations (only through BinaryStore)
├── process              ProcessAdminController, the Process Service boundary, process groups,
│   │                    run-as-user, WorkflowReferenceScanner, ProcessTools (MCP)
│   ├── task             TaskAdminController, TaskViewAssembler, TaskEventBroadcaster, TaskEventListener
│   ├── dmn              DecisionAdminController, DmnEngineConfig, its persistence
│   ├── script           ProcessScriptEngineFactory, the Groovy script engine (script tasks)
│   └── engine           ProcessEngineConfig, the Flowable persistence (28 data managers)
├── peering              fulfilling peering, the face the rest of the graph uses: ForeignOrigin, PeeringOrigins,
│   │                    ProxyResolver, LentKind, PeeringCommitObserver, NoPeeringAutoConfiguration
│   └── exchange         what both sides share: Delivery, PeeringClient, request and response signing, the
│       │                handshakes, PeeringProblems, PeeringMaintenanceFilter, PeeringAutoConfiguration
│       ├── outbound     lending to peers: the outbox and content outbox stores, PeeringOutboxObserver,
│       │                PeeringDispatcher, Transfers, OutboundStateStore, PeerFailure, PeeringTypeLending,
│       │                PeeringLookups
│       └── inbound      receiving from peers: InboundDeliveryService, ProxyReceiver, its controllers,
│           │            InboundStateStore, InboundRefusalStore and InboundRefusalService, PeeringOriginStore,
│           │            held copies, the journal's coordinator, LentSchemaGuard
│           └── journal  what was received, as the ledger is to items: the entries, JournalStoreReader/Writer,
│                        PeeringJournalStore
├── runtime
│   ├── background       BackgroundWorker, BackgroundTask, BackgroundWorkSource, BackgroundWorkStatus,
│   │                    the Background work card: BackgroundWorkController, BackgroundWorkVisibility
│   ├── problem          OperationalProblems (every area answers), OperationalProblemsService and
│   │                    its controller, AreaFailed, ProblemAction
│   ├── cluster          ClusterService, ClusterServiceImpl (from cluster/impl), ClusterAutoConfiguration,
│   │   │                ForwardedHeadersEnvironmentPostProcessor
│   │   └── config       discovery: standalone, multicast, TCP/IP, Kubernetes, AWS
│   ├── event            ClusterEventBroadcaster, SseEmitterRegistry, ClusterEventVisibility
│   ├── error            ApiExceptionHandler, ErrorResponses, ErrorPageController, RequestTraceFilter
│   ├── mcp              how the graph is reachable over MCP: the transports, McpPrincipalResolverAdapter
│   ├── telemetry
│   └── startup          DomainInitializer
├── sql                  SqlFragment, Page, JsonbProperties, Comparison, ValueType
└── ui                   admin UI and extension hosting, branding
```

### 3.1 The areas

| Area | What it's about |
|---|---|
| `configuration` | Configuring the system, and changing configuration safely: the schema, access rules (roles, grants, groups, categories, category decisions), peers and what's lent to them, changesets that draft changes, the change log they reconcile against, and sandboxes to try them out in |
| `security` | Who someone is (users, signing in, the principal), the gates that make access hold, and keeping secrets safe. What people may do is `configuration.access` |
| `inventory` | What the domain holds, by kind: items and binaries, each with its links, its projections and mutations, and (for items) their ledger and conformance; and the filter language projections share |
| `process` | Processes started by an event, a schedule or a person, outside the write (rationalization §6.1): tasks, DMN, scripts, the engine |
| `peering` | Fulfilling peering: lending to and receiving from other domains, as `configuration.peering` sets it up |
| `runtime` | The system as a whole: cluster, events, errors, problems, background work, MCP, telemetry, startup. It spans the areas: error handling, the Background work card and seeding a domain each touch several |

Two shared packages sit beside the areas. They aren't areas, but a different kind of package:

| Package | What it is |
|---|---|
| `sql` | The plumbing every area's stores use. Anything may use it, and it uses nothing else in the graph |
| `ui` | How the domain presents itself to people: hosting the admin UI, mounting other modules' extension UIs (an extension point the DAM module builds on), branding. Signing in stays in `security.identity.signin` |

### 3.2 Boundaries

- **Storage isn't an area.** Each subject keeps its own stores (rationalization §2 rule 6 already gives each store its
  own tables). Only the shared SQL plumbing goes to `sql`.
- **`runtime` is central, and may know the areas.** Some things are better in one place than spread subject by
  subject: error handling (`ApiExceptionHandler` renders every area's refusals), seeding a domain
  (`DomainInitializer`), the Background work card. Their subject-specific parts stay with their subjects.
- **`runtime` asks; the areas answer.** Problems are a question every area answers (`OperationalProblems`), worked
  out from its own state when asked. Background work is the same: each area reports its own.
- **Background work.** The facility is in `runtime.background`: `BackgroundWorker`, `BackgroundTask`, and the
  Background work card. Each piece of work goes with its subject: conformance promotions with
  `inventory.item.conformance`, category recalculation with `access.category`, and later peering transfers and
  schema-evolution migrations.
  - Each area has a `BackgroundWorkSource`, which returns its current work as `BackgroundWorkStatus`es. The card
    collects from every source.
  - `BackgroundWorkStatus` is an interface with what every kind of work has: its kind, a label, an optional scope
    (a sandbox, a peer), when it started and last made progress, and done of total where it can be counted.
  - Each kind of work is a record implementing it, carrying what's particular to that work ("copying 1000 items to
    peer Y", "migrated 800 of 200000 items"). Its JSON carries the kind, and the card renders each kind its own way,
    falling back to the common fields for a kind it doesn't know.
  - A status's scope says which sandbox it's for. A sandbox's own category state, shown to the people in it
    (`SandboxCategoryController`: each type's progress and how many items differ from live), isn't background work,
    and stays with categories.
- **The change log is configuration's.** It records configuration changes (schema, users, groups, memberships,
  grants), appended by the store making each in the same transaction, and changesets reconcile against it, so it's
  `configuration.changelog`. A `security` store writing to it is a service call across areas, which is allowed.
- **A link lives with the record that holds it.** An item's links, to other items and to binaries, are part of its
  register record (each end moves forward when the item's record is replaced), so they're in `inventory.item`.
  Binaries' links to each other are in binary space, which binaries never leave for the item register (binary-space
  plan), so they're in `inventory.binary`. There's no `links` package: it would cut items off from their own
  links, and "links" alone doesn't say which kind.
- **Groups are access, not identity.** A user is someone who signs in; a group is a way of granting access to
  people, and changesets draft groups and their memberships. The principal resolver in `security.identity.principal`
  reads group memberships when it builds the principal, which rationalization §2 allows (anything may read a store).
- **`security` and `configuration.access` divide access.** `configuration.access` decides what people may do: the
  policy, which changesets and sandboxes draft. `security` is what makes it hold: who someone is, the gates, and
  the secrets. It's the name admins already see for the sign-in providers ("security settings").
- **The principal is a user.** Every principal is one: peers act through a service user per relationship, processes
  as a stored user. The principal is that user as they act right now (refreshed each request, so a change to their
  groups or admin flag applies at once), and who's impersonating them if anyone. It sits beside users, in
  `security.identity.principal`, a package of its own so that `NtrlocPrincipal`'s package-private constructor keeps
  guaranteeing that a principal came from resolving a real user. That's too important to leave to an ArchUnit rule.
  `TestPrincipals` moves to the matching test package. The rationalization doc's "identity component" is the
  principal resolver.
- **Enforcement is the gates, not every check.** `security.enforcement` holds what nothing gets past: signed in,
  the admin paths, a principal on every service call. Grants are applied where data is touched, in projection and
  mutation, and stay in `inventory.item.projection` and `inventory.item.mutation`.
- **Secrets have one owner.** `security.secret` keeps every secret ntrloc holds in its own database (§6.4); owners
  hold a reference, and nothing else encrypts or decrypts.
- **Category decisions.** Everything about them is in `configuration.access`:
  - `pipeline`: defining them, the pipeline itself and evaluating it, deciding as an item is written, their drafts;
  - `lang`: the condition language, with its predicates in `lang.predicate`. Today it's the misleadingly named
    `graph/access`;
  - `category`: the categories, manual assignment, recalculation, drafts, sandbox.

  Two things stay elsewhere:
  - **The attribution records** (`CategoryAttribution`, `PipelineAppliedCategory`, `ManuallyAppliedCategory`) say
    why an item gained or lost a category: which pipeline, or which person and why. They're part of the ledger's
    entries, which must stay readable however the rules change, so they stay with the ledger in `inventory.item.ledger`.
    The pipeline code depends on them, not the other way round.
  - **`CategorySource`** tells a read where items' categories come from: live's register, or a sandbox's own. It's
    read plumbing, in `inventory.item`.
- **Processes.** Of rationalization §6.1's two families, only the one outside the write is in `process`. State
  machines and mutation modification and validation run inside the commit, as steps of the write path, so running
  them is in `inventory.item.mutation`; a state machine's definition is in `configuration.schema.state`. A process's use is
  a schema binding (§6.3), so bindings are in `schema` too; `process` runs them. DMN is `dmn`, so that "decisions" means only
  category decisions.
- **Each kind owns its whole stack.** `inventory.item` and `inventory.binary` each hold their store and the executor
  that runs a resolved query against it; their `projection` (and for items, `mutation`) children sit above that, and
  items' `ledger` and `conformance` are children of `item`. The kinds mirror each other, down to the names
  (`ItemProjectionEngine`, `BinaryProjectionEngine`). Nothing is cut apart:
  - An item projection uses `BinaryReadService` for display binaries, an ordinary dependency.
  - Item–binary links live in the item register, so changing them is an item mutation.
- **What faces callers, and what doesn't.** The `item.projection` and `item.mutation` services act for a principal
  and apply their rights (`ItemReadService`, `ItemWriteService`). Binary space's interface (`BinaryReadService`,
  `BinaryWriteService`) applies none, and its callers hand it only binaries they may reach. So it sits at
  `inventory.binary`'s root, beside `BinaryStore`, which only it uses.
- **One filter language.** The predicates both kinds take, and transition guards use, are `inventory.lang`. The
  category decisions' condition language (`configuration.access.lang`) is a different one (§7).
- **Binaries are split like items.** A binary type is defined in the schema (`configuration.schema.binarytype`), next
  to item types; binaries are held in the inventory (`inventory.binary`), as the Inventory screen shows them. What
  would make binaries an area of their own (renditions, the media processor's results) lives in the DAM module.
- **MCP tools live with their subject**, as controllers do: both are I/O (rationalization §3). `SchemaTools` in
  `configuration.schema.type`, `ProjectionTools` and `MutationTools` in `inventory.item.projection` and
  `inventory.item.mutation`, `ProcessTools` in `process`. What makes the graph reachable over MCP (the transports,
  the principal adapter) is `runtime.mcp`.
- **Cross-subject calls** follow rationalization §2: anything may read a store, and only the owner of an invariant
  writes. The package structure adds no rule of its own here. It just makes the owner obvious.

---

## 4. Open questions

Decided class by class in the map (`ntrloc-package-structure-map.md`, "Decisions"). Still open:

| Open | Where it stands | Needed by |
|---|---|---|
| Splitting `peering` | Done (2026-12-22): the configuration of peers is `configuration.peering`, the fulfilment stays in `peering`, as the schema is to the inventory (map decision 23); `peering` keeps the face the graph uses; `peering.exchange` what both sides share, with `exchange.outbound`, `exchange.inbound` and `inbound.journal` (decisions 24, 25) | |
| Large packages | Done (2026-12-22): `item.mutation` and `item.projection` keep what they're asked and answer in their `lang`; the pipeline's shapes joined the conditions in `access.lang` | After the moves, when the classes are easier to survey in place (map, "Large packages") | Nothing: they move as they are |
| `CsrfController` | Done (2026-12-23): deleted. CSRF protection is on: the XSRF-TOKEN cookie, sent back by the UIs as the X-XSRF-TOKEN header or a form's `_csrf` field; requests with an Authorization header are exempt; sign-out is a POST (`SecurityConfig`) | |
| `SecurityProperties` and `AuthProperties` | Done (2026-12-23): every setting is under `graph.security.*`, by the package that reads it: `IdentityProperties`, `EnforcementProperties`, `SecretProperties` (map decision 26) | |
| The held-copies module's name | Deferred until core is done (§7) | Its own renaming, after step 10 |
| A common contract for draftable subjects | For when schema drafts arrive (§7) | Not this refactoring |
| One predicate language or two | A design question (§7) | Not this refactoring |

---

## 5. Terminology: binaries, not files

Binaries are not files. A binary is content with its own identity, properties and links; a file is one way bytes sit
on disk or arrive in an upload. Packages, classes, settings, comments, UI text and docs say **binary**. "File" stays
only where it really is a file: the storage adapter's files on disk, an uploaded multipart file, a `filename`
property.

To revise. All of these come from the operational-problems work (§3.7 there):

- **Text an admin sees.** Two refusal texts in `PeeringDispatcher`, shown under Operations: "A file (…) arrived…"
  (`CONTENT_MISMATCH`) and "A file (…) can't be sent: …" (`FAILED`).
- **A setting.** `ntrloc.peering.small-file` (`PeeringProperties.smallFile`), the size from which a binary counts as
  large for transfer slots. Becomes e.g. `small-binary`. Nothing in this repo or the experimental one sets it.

The text an admin sees and the setting are behavior changes, so they're step 0's, not a move's. Comments, class
names and docs change with each area as it moves.
- **Comments.** `PeeringContentOutbox`, `Transfers`, `PeeringDispatcher`, `PeeringOutbox`, `DeliveryScope`,
  `PeeringProblems`, `PeeringProperties`, and the `peering_content_outbox` comment in the baseline migration.
- **Docs.** `ntrloc-operational-problems-design.md`, step 5's Built note ("Files as units", "file links") and §3.7.

**Which link.** "Binary link" means an item–binary link in `BinaryLinkRegister` but the binary–binary one in
`BinaryLinkStore`. The schema's admin views already have the convention, as do the tables: `AdminBinaryLinkView` is
item–binary, `AdminBinaryBinaryLinkView` (and `register_binary_binary_link`) binary–binary. Item–binary keeps
"BinaryLink" (about 20 classes in mutation, the ledger, the journal, the register, the schema), and binary space's
classes are renamed to match as they move (step 10):

| Today (binary–binary) | Becomes |
|---|---|
| `BinaryLinkStore`, `BinaryLinkStoreReader`, `BinaryLinkStoreWriter` | `BinaryBinaryLinkStore`, `…Reader`, `…Writer` |
| `BinaryLinkRecord` | `BinaryBinaryLinkRecord` |
| `BinaryLinkProjectionSpec` | `BinaryBinaryLinkProjectionSpec` |
| `ProjectedBinaryLink` | `ProjectedBinaryBinaryLink` |

Class names don't reach stored data or the API: ledger entries and mutations are told apart in JSON by explicit names
(`ITEM_CREATE`, `CREATE`, …).

A broader sweep of the codebase and docs for "file" meaning a binary belongs with the moves: each area is checked as it
moves (§6).

---

## 6. Moving there

### 6.1 What depends on today's packages

Other modules import from the starter, so each move breaks something outside core until they're updated:

| Module | Imports from |
|---|---|
| DAM module | `db.partition.binary` (16), `db.partition.binary.event` (3), `db.partition.register.event` (2), `domain`, `db.partition.schema`, `db.partition.process` |
| Held-copies module | `graph.peering` (6), `org.ntrloc.peering` (5), `db.partition.schema` (2), `db.partition.register` (2), `principal`, `db.partition.binary` |
| Product and warehouse runtimes | `db.partition.schema.definition.mutation` (9), `db.partition.schema.definition` (6), `security` (2), `domain` (2), `db.partition.schema` (2), `db.partition.binary.storage` (2) |
| `runtimes/domain-1` | `security`, `db.partition.binary.storage` |

Package names also appear as strings in a few places, which an IDE move may not update:

- `META-INF/spring/…AutoConfiguration.imports`: `org.ntrloc.graph.peering.NoPeeringAutoConfiguration`,
  `org.ntrloc.peering.PeeringAutoConfiguration`.
- `META-INF/spring.factories`: the environment post-processors, by class name (`NtrlocTelemetryEnvironmentPostProcessor`,
  `ForwardedHeadersEnvironmentPostProcessor`, `BinaryUploadMultipartEnvironmentPostProcessor`).
- `ClusterAutoConfiguration`: `@ComponentScan("org.ntrloc.graph.cluster")`.
- The tests' `TestApplication` and `PeeringDomainApplication`: they scan `"org.ntrloc.graph", "org.ntrloc.ui.hosting"`.
  This becomes just `org.ntrloc.graph` once UI hosting moves in.
- The OpenTelemetry meter name `"org.ntrloc.graph"` (`TransitionSampler`), and `ErrorResponses`' `"org.ntrloc."`
  prefix check. Neither breaks.
- **Process scripts' import packages**: `graph.process.script.import-packages` lists `org.ntrloc.graph.projection`
  and `org.ntrloc.graph.mutation` in `runtimes/domain-1`, `product-domain` and `warehouse-domain`, so script tasks
  can name their classes simply. Step 10 changes them to `inventory.lang`, `inventory.item.projection` and
  `inventory.item.mutation`; `inventory.item.projection.lang` and `inventory.item.mutation.lang` join them after the moves. An out-of-date entry only fails when a script runs, so step 0 makes
  `ProcessScriptEngineFactory` refuse to start on an entry with no classes.
- **Logging levels**: the starter's test `application.yml` names `org.ntrloc.graph.events` (becomes `runtime.event`)
  and `org.ntrloc.graph.db.partition.schema.SchemaManager`, which no longer exists; that line goes. Nothing breaks,
  logging just goes quiet.

A known risk no refactoring reaches: a script inside a deployed process definition can spell out a full class name,
and definitions are stored in each domain's database. Local databases can be reset; a real domain's scripts need
checking against the map before it upgrades.

The runtimes' `@SpringBootApplication` sits in `org.ntrloc`, so it scans everything below it, and moves within
`org.ntrloc.graph` need no change there.

### 6.2 How

- **First, the full map:** `ntrloc-package-structure-map.md`, every class's current package and its new one. Its
  "Decisions" section records the judgment calls made class by class; "Large packages" holds the ones left.
- **One area per step**, the full suite green after each (`mvn clean install` from the repo root: `clean`, so moved
  classes don't linger in `target/`), then the other modules updated and built.
- **Moves are done with IntelliJ's Move refactoring**, which updates imports, string references it can see, and tests.
  The string references in §6.1 are checked by hand.
- **Drafts move with their subjects.** When `access.role` moves, `ChangesetRole*` moves with it, and today's
  `changeset` package shrinks step by step to what's about changesets themselves.
- **The ArchUnit rules (§2.6) arrive with the first move**, scoped to the areas already moved, and widen as areas
  land.
- **Terminology (§5) is fixed in each area as it moves**, except what people see or configure, which is step 0's.
- **No behavior changes.** A bug found along the way goes in known issues (`docs/known-issues.md` in the experimental repo).

### 6.3 Order

Fewest outside dependents first. Some areas depend on each other (`security` and `configuration.access`,
`configuration.schema` and `configuration.access`), which rationalization §2 allows; a move changes neither behavior
nor dependencies, so either of such a pair may go first.

0. **Before any move: five changes in place**, each on its own, the full suite green after each. They change
   behavior or shape, so they're kept apart from the moves, which change neither.
   - **Test code leaves production.**
     - Delete `TestController` (`/public`, `/me`: debugging left from setting up sign-in), and take `/public` out of
       `SecurityConfig`'s always-permitted paths (and the comments in `SecurityConfig` and `AuthProperties` that
       name it).
     - Move `AuthorizationTestDataInitializer` to `src/test`. It runs only when `graph.security.seed-test-data` is
       true, which only `src/test/resources/application.yml` sets; remove the `seed-test-data: false` lines from
       `runtimes/domain-1` and `release` (the experimental repo's runtimes have them too).
     - Move `HelloWorldDelegate`, `processes/hello-world.bpmn20.xml` and `decisions/approval-decision.dmn` to
       `src/test`. Nothing in production deploys them (`ProcessTestDomainInitializer`, in `src/test`, does), but
       they ship in every domain's jar and `HelloWorldDelegate` is a production bean. They can't simply be deleted:
       `ProcessEngineIntegrationTest`, `ProcessAdminControllerIntegrationTest`, `TaskAdminControllerIntegrationTest`
       and `DecisionAdminControllerIntegrationTest` use them, and they're the engine's only proof that a service
       task resolves a Spring delegate and that a finished process leaves no variables behind. Update the comments
       in `ProcessEngineConfig`, `DeploymentDataManagerImpl` and `ExecutionDataManagerImpl` that call them
       production resources.
   - **Split `ChangesetAccessService`.** Its notice methods are about the changeset itself, so they move into
     `ChangesetService`, named for what they are: live changes, made since the changeset started, to elements it
     also changes, that it hasn't acknowledged. They're informational and never block apply, unlike conflicts.
     - `notices(scope)` becomes `ChangesetService.unacknowledgedLiveChanges(scope)`.
     - `acknowledge(scope, elementKey, seq)` becomes `ChangesetService.acknowledgeLiveChanges(...)`.
     - `copyInto(original, clone)` goes into `ChangesetService`, still called by `ChangesetCloneService`.
     - `ChangesetNotice` is renamed `LiveChange`, and `ChangesetNoticeStore` `LiveChangeAcknowledgementStore` (it
       keeps `changeset_notice_ack`).
     - The rest (grants, held roles, a user's grants, effective groups, whether a principal exists, as the changeset
       would have them) stays as `ChangesetAccessService`, and moves to `configuration.access` in step 7.
   - **Binaries, not files, where people see it** (§5): the two refusal texts in `PeeringDispatcher`, and the
     setting `ntrloc.peering.small-file` renamed (e.g. `small-binary`).
   - **Script import packages fail fast** (§6.1): `ProcessScriptEngineFactory` refuses to start if an
     `import-packages` entry holds no classes.
   - **Background work reports through typed sources** (§3.2). Today `BackgroundWorkController` injects six
     subjects' own services: category recalculations and their failures, sandbox work, three kinds of conformance
     promotion, and transition counts due. Instead:
     - `runtime.background` gains the `BackgroundWorkStatus` interface (kind, label, optional scope, started, last
       progress, done of total) and `BackgroundWorkSource`.
     - Each of today's seven sections becomes a kind: a status record implementing the interface, carrying what its
       section shows now, and each subject provides a source. Recalculation failures and transition counts are kinds
       too, with no done of total.
     - `BackgroundWorkController` collects from every source. `SandboxWorkReport` is deleted.
       `SandboxCategoryController` stays as it is: it serves the sandbox's own category state, not background work.
     - `TransitionSampler`'s counts may not be a `BackgroundTask` today; check how they run when it becomes a source.
     - The Operations screen's card renders each kind with its own component, as each section does now, falling back
       to the common fields for an unknown kind. What it shows doesn't change.

1. **`runtime`, `sql` and `ui`**, now including problems and background work. Brings `telemetry` and `ui.hosting`
   under `graph`. Draft/live isolation switches from packages to names here (§2.6), before any draft or sandbox
   form leaves today's packages: the first is `SandboxSchemaController`, in step 4.
2. **`configuration.changelog`**: many stores write it, so it moves before them.
3. **`peering`**: merges `org.ntrloc.peering` and `graph.peering` into one package, and the journal and its
   coordinator move in. Nothing changes visibility: peering's internals stay package-private. Then the held-copies
   module is updated.
4. **`configuration.schema`**. Then the runtimes are updated (schema mutation records).
5. **`security`**: users, the principal, sign-in, enforcement, `SecretCipher`.
6. **The secret store (§6.4)**, a change of its own. The "only `SecretStore` uses `SecretCipher`" rule arrives with
   it. It also encrypts the two peering keys, so it reaches back into `peering`.
7. **`configuration.access`**, with role, grant, group, category and pipeline drafts, `ChangesetAccessService`, and
   the condition language split into `lang` and `lang.predicate`. Today's `changeset` package is left with what's
   about changesets themselves.
8. **`configuration.changeset` and `configuration.sandbox`**: whatever's left is checked against §2.3.
9. **`process`**.
10. **`inventory`**, in its new shape. It's the largest area (187 classes), with the most outside dependents, so it
    goes last, in two halves:
    - **10a. `inventory.lang` and `inventory.item`** with `projection`, `mutation`, `ledger` and `conformance`, and
      the renames `ItemProjectionEngine`, `ItemReadService`, `ItemWriteService`. The runtimes' `import-packages`
      change here (§6.1).
    - **10b. `inventory.binary`** with `projection` and `storage`, the `BinaryBinaryLink…` renames (§5), and
      `ProjectedBinary`'s two constants moved to `BinaryRecord`. Then the DAM module, which uses `BinaryReadService`,
      `BinaryWriteService` and the binary events, is updated.

### 6.4 A store for secrets (step 6, its own change; built 2026-12-22)

Secrets ntrloc keeps in its database are columns in their owners' tables today, and only some are encrypted:

| Table | Column | Encrypted |
|---|---|---|
| `security_ldap_config` | `bind_password_encrypted` | yes |
| `security_oidc_provider` | `client_secret_encrypted` | yes |
| `security_saml_provider_key` | `private_key_encrypted` | yes |
| `peering_outbound` | `private_key` | no (design summary §11.6) |
| `peering_inbound` | `target_private_key` | no (design summary §11.6) |

`security_local_credentials.password_hash` and `security_personal_access_token.token_hash` stay where they are: they're
one-way hashes, not secrets anyone decrypts.

`SecretStore` makes them consistent, the way `BinaryStore` owns its storage adapter:

- it owns a `secret` table (id, encrypted value, when set); owners hold a `secret_id` referencing it, in place of
  the columns above;
- `SecretCipher` is package-private behind it: the only way to keep a secret is through `SecretStore`, so none ends
  up in plain text, and the two peering keys are encrypted by the same move (closing §11.6);
- an owner removed removes its secret, in the same transaction: the sign-in services, which encrypted and decrypted
  before, keep, read and remove theirs; peering's relationship store keeps and removes the two keys. A test
  (`SecretOwnershipIntegrationTest`, and `PeeringRelationshipStoreTest` for peering) checks every `secret` row has
  exactly one owner;
- without `graph.security.secret.key`, nothing that needs a secret can be saved: the sign-in providers refuse, as
  before, and so does peering, both asking for a relationship and accepting a request;
- "what secrets do we hold?" has one answer, and rotating `graph.security.secret.key` becomes a single job over one
  table. The rotation job itself isn't part of this step.

It changes the schema, so it's a step of its own, not part of the moves. It goes into the baseline migration, and
existing databases are reset: nothing is carried over. That works only while no domain's data has to survive. The
peering keys can't be encrypted by SQL (the key lives outside the database), so if a domain's data must be kept by
then, a Flyway `JavaMigration`, run as a Spring bean with the cipher injected, moves each value into `secret` instead.

---

## 7. Noticed along the way

- **No common contract for draftable subjects.** `ChangesetApplyService` (and clone and impact) inject each subject's
  draft service, and `AppliedChangeset` has a field per subject. A contract (stage a change, say what changed, report
  conflicts, apply) is worth designing when the next draftable subject arrives; schema drafts are the likely one.
- **Two predicate languages.** `inventory.lang` (projection filters, transition guards) and
  `configuration.access.lang` (category decision conditions) each have a `Predicate` and a `PredicateEvaluator`, and
  overlap in what they test. Whether they should become one is a design question, and a behavior change, so it's
  outside this refactoring.
- **`TestPrincipals` makes principals without resolving a real user.** That may be fine for unit tests that never
  reach authentication, but it sits uneasily with "real users, real auth" in tests; its 49 users are worth a look.
- **The experimental repo still has the old `ntrloc-peering` folder** (33 classes). It's untracked, no longer a module,
  and left over from moving peering into core.
- **The held-copies module needs a better name** than `ntrloc-peering-copies`. Candidates: `ntrloc-held-copies`
  (matches `HeldCopies` and "held as copies" on screen); `ntrloc-peering-replicas` (too narrow if continuity after a
  relationship ends comes); `ntrloc-peering-materialized` (an internal term). Deferred until core is in shape.

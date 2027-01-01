# ntrloc — Package Structure Map

> **DRAFT (2026-12-21, revised 2026-12-22 after review).** Where every class in `domain-graph-starter` goes, under `ntrloc-package-structure-plan.md`.
> Nothing has moved yet. Generated from the source tree: 758 files (classes, plus `package-info`), each placed by its
> current package's default and, where a package splits, by class.

Destinations are relative to `org.ntrloc.graph`. "From" is the current package, relative to `org.ntrloc.graph` where
it's under it. **Check** marks a judgment call to confirm before moving.

## 1. Summary

| Package | Classes |
|---|---:|
| `configuration.schema` | 11 |
| `configuration.schema.type` | 17 |
| `configuration.schema.mutation` | 50 |
| `configuration.schema.view` | 7 |
| `configuration.schema.view.admin` | 20 |
| `configuration.schema.view.user` | 11 |
| `configuration.schema.list` | 7 |
| `configuration.schema.state` | 4 |
| `configuration.schema.revision` | 9 |
| `configuration.schema.history` | 4 |
| `configuration.schema.binarytype` | 16 |
| `configuration.access` | 4 |
| `configuration.access.role` | 20 |
| `configuration.access.grant` | 10 |
| `configuration.access.group` | 11 |
| `configuration.access.category` | 17 |
| `configuration.access.pipeline` | 20 |
| `configuration.access.lang` | 30 |
| `configuration.access.lang.predicate` | 43 |
| `configuration.changeset` | 23 |
| `configuration.changelog` | 6 |
| `configuration.sandbox` | 12 |
| `security.identity.user` | 7 |
| `security.identity.principal` | 5 |
| `security.identity.signin` | 21 |
| `security.enforcement` | 3 |
| `security.secret` | 2 |
| `inventory.lang` | 9 |
| `inventory.item` | 19 |
| `inventory.item.projection` | 14 |
| `inventory.item.projection.lang` | 26 |
| `inventory.item.mutation` | 19 |
| `inventory.item.mutation.lang` | 27 |
| `inventory.item.ledger` | 21 |
| `inventory.item.conformance` | 16 |
| `inventory.binary` | 26 |
| `inventory.binary.projection` | 9 |
| `inventory.binary.storage` | 5 |
| `process` | 11 |
| `process.task` | 4 |
| `process.dmn` | 7 |
| `process.script` | 4 |
| `process.engine` | 29 |
| `configuration.peering` | 9 |
| `peering` | 7 |
| `peering.exchange` | 12 |
| `peering.exchange.outbound` | 11 |
| `peering.exchange.inbound` | 16 |
| `peering.exchange.inbound.journal` | 12 |
| `runtime.background` | 4 |
| `runtime.problem` | 9 |
| `runtime.cluster` | 7 |
| `runtime.cluster.config` | 6 |
| `runtime.event` | 7 |
| `runtime.error` | 5 |
| `runtime.mcp` | 4 |
| `runtime.telemetry` | 1 |
| `runtime.startup` | 1 |
| `sql` | 5 |
| `ui` | 11 |
| `(src/test)` | 2 |
| `(removed)` | 2 |

## 2. Decisions

Decided (2026-12-21):

1. **Test code leaves production.** `TestController` is deleted, with `SecurityConfig`'s `/public` permit: its
   `/public` and `/me` endpoints were debugging left from setting up sign-in. `AuthorizationTestDataInitializer`
   moves to `src/test`; it runs only when `graph.security.seed-test-data` is true, which only the tests set, so the
   runtimes' `seed-test-data: false` lines go too.
2. **`HelloWorldDelegate`, `processes/hello-world.bpmn20.xml` and `decisions/approval-decision.dmn` move to
   `src/test`**: early test code, shipped in every domain's jar though only a test initializer deploys them. Not
   deleted: four process tests use them, and they're the engine's only proof that a service task resolves a Spring
   delegate and that a finished process leaves no variables behind (plan §6.3, step 0).
3. **`ChangesetAccessService` is split** before the moves (revised 2026-12-22). Its notice methods (`notices`,
   `acknowledge`, `copyInto`) move into `ChangesetService` as `unacknowledgedLiveChanges` and
   `acknowledgeLiveChanges`: they're about the changeset itself. `ChangesetNotice` becomes `LiveChange` and
   `ChangesetNoticeStore` `LiveChangeAcknowledgementStore`. The rest (access as the changeset would have it) moves to
   `configuration.access`, beside `AccessService`.
4. **`ChangesetImpactService` stays in `configuration.changeset`**: a report on the changeset as a whole (who gains
   or loses access, warnings, category moves), not one subject's draft form.
5. **Background work reports through typed sources** (revised 2026-12-22; plan §3.2). Each area provides a
   `BackgroundWorkSource`, returning records that implement `BackgroundWorkStatus` (kind, label, optional scope,
   started, last progress, done of total), each carrying what's particular to its kind of work. The card collects
   from every source. `SandboxWorkReport` goes; `SandboxCategories` provides a source. `SandboxCategoryController` stays
   as it is (2026-12-22): it serves the sandbox's own category state to the people in it, which isn't background
   work, so it goes with categories in `configuration.access.category`.
6. **`ItemBinaryContentController` and `BinaryAddresses` go to `inventory.item.projection`**: both reach a binary's
   content through the item and link holding it, with their rights. `BinaryAddresses`, a static utility building
   those paths, is renamed `BinaryContentPaths`.
7. **`AllowedValue` stays in `configuration.schema.list`, renamed `AllowedControlledListValue`.**
8. **Peering, by which side runs each class** (recorded in the map's notes; the package stays whole, decision 18): `LentKind`, `LentBinaryLink`, `LentNameTakenException`,
   `LentSchemaGuard` and `PeeringBinaryController` are the receiving side's; `PeeringCommitObserver`, `PeerStates`,
   `PeerFailure` and `PeeringLookups` the lending side's; `PeeringMaintenance` and `PeeringCleanup` the
   relationship's.

9. **`security` replaces `identity`** (plan §3, §3.2): who someone is, the gates that make access hold, and
   keeping secrets safe. What people may do stays in `configuration.access`.
   - `security.identity.user`: users.
   - `security.identity.principal` (revised 2026-12-22): the principal and its resolvers, a package of its own so
     `NtrlocPrincipal`'s package-private constructor keeps guaranteeing it came from resolving a real user; too
     important for an ArchUnit rule. `TestPrincipals` moves to the matching test package.
   - `security.identity.signin`: the sign-in methods and their providers, and creating accounts on first sign-in.
     `SecurityProperties` moves as it is (2026-12-22): folding it into `AuthProperties` would rename its settings
     (`graph.security.*` to `graph.auth.*`), which is a configuration change, not a move (plan §4).
   - `security.enforcement`: `SecurityConfig` (the filter chain every request passes) and `MethodSecurityConfig` (a
     principal on every service call). `CsrfController` is placed here, but it's dead while CSRF protection is off
     (known-issues): it's deleted, or made real here, when that's settled.
   - `security.secret`: `SecretCipher`, package-private behind a planned `SecretStore` (plan §6.4), a change of its
     own.

10. **`operations` folds into `runtime`**, which covers the system as a whole (plan §3.1). Problems go to
    `runtime.problem`; background work, the facility and the card, to `runtime.background`. The change log is
    configuration's record of its changes, which changesets reconcile against, so it goes to
    `configuration.changelog`, with its retention; `OperationsAdminController`, whose only job is that retention, is
    renamed `ChangeLogRetentionController`.

11. **`runtime` may know the areas** (2026-12-22). Central error handling (`ApiExceptionHandler`'s per-subject
    handlers), `DomainInitializer` and `ErrorResponses`' use of branding stay as they are; the "knows no subject" rule
    is dropped.
12. **`inventory` is organized by kind** (2026-12-22; plan §3.2). `item` and `binary` each own their stack:
    store and executor at the root, `projection` (and `mutation`) beneath; `ledger` and `conformance` are children of
    `item`. `ProjectionEngine` → `ItemProjectionEngine`, `EntityReadService` → `ItemReadService`,
    `EntityWriteService` → `ItemWriteService`. `BinaryReadService` and `BinaryWriteService` stay at `binary`'s root:
    they apply no rights and are binary space's interface over its store. `CollectionProjectionResult` is the
    register's raw output, so it's in `item`, as `BinaryProjectionRecords` is in `binary`.
13. **`inventory.lang`** holds the filter language every projection, and transition guards, use: the projection
    predicates, `Operator` and `PredicateEvaluator`.
14. **Today's `graph/access` splits three ways** (2026-12-22): the pipeline itself into `access.pipeline`, the
    condition language into `access.lang`, and the 43 predicates into `access.lang.predicate`.
15. **The secret store is step 6**, straight after `security` (plan §6.3, §6.4).
16. **No schema drafts exist yet.** `changeset_element` is the per-element version guard on drafts, part of
    `ChangesetStore`, and stays in `configuration.changeset`.
17. **Open transitions' progress goes with conformance** (2026-12-22): the `transition` classes count items against
    the schema, so they're in `inventory.item.conformance`; `schema.revision` keeps what defines revisions.
18. **`peering` stays one package for now** (2026-12-22). Most of its classes are package-private by design; splitting
    it would make about 28 public. Whether and where to split is decided after the moves (plan §4).
19. **`configuration.schema.view` keeps today's split** (2026-12-22): `view.admin` and `view.user` moved as they were,
    four levels below `graph`, leaving 7 classes in `view` itself.
20. **`inventory.item.mutation.lang`** (2026-12-22, after the moves): what a caller sends (the requests), what each change
    came to (the results) and the answer to each call (the responses), 27 public records. `MutationValidation` is
    renamed `MutationValidationResponse`. What carries a request out (19) stays in `item.mutation`. `lang` is the
    vocabulary a subject is spoken to in, an expression language or a message's shape; `item.projection` follows suit.
21. **`inventory.item.projection.lang`** (2026-12-22, after the moves): what's asked (specs and facet filters) and
    what comes back (results, the projected shapes, the edit view), 26 public records. The predicates stay in
    `inventory.lang`, shared with binaries. What carries a projection out (14) stays in `item.projection`.
22. **The pipeline's shapes join `configuration.access.lang`** (2026-12-22, after the moves): its blocks, routes and
    diagram, which an admin saves, sit beside the conditions its gates test, as the one language category decisions
    are written in (30). `access.pipeline` (20) keeps defining, evaluating, deciding and drafts. Also corrected that
    day: step 7 had put all of today's `graph/access` in `lang.predicate`; it's now split as decision 14 says.
23. **Peering splits into its configuration and its fulfilment** (2026-12-22, after the moves), as the schema is to the
    inventory. `configuration.peering` (9): `PeeringRelationshipStore` with top-level `OutboundRelationshipRecord` and
    `InboundRelationshipRecord`, `PeeringRelationshipService` (every read and write of relationships: the inbound
    decisions checked, the rest straight to the store), `PeeringLendingService` (what's lent and what may be),
    `PeerPrincipals`, `PeeringMaintenance`, `PeeringAdminController`, `PeeringAdminViews`. `peering` (55) keeps the
    fulfilment. Done first, in place: the relationship rows' delivery state moved to `peering_outbound_state` (was
    `peering_peer_state`) and a new `peering_inbound_state` (`PeerStates`, new `InboundStates`); `OutboundRelationships`
    became `OutboundHandshake` and `InboundRelationships` `InboundHandshake`, its decisions going to the service; the
    lending rules left `PeeringTypeLending`. What crosses the line is public, and an ArchUnit rule keeps the rest of the
    graph out of it.
24. **`peering` keeps its face; `peering.exchange` the rest** (2026-12-22, after decision 23). `peering` (7) is what
    the rest of the graph uses: `ForeignOrigin`, `PeeringOrigins`, `ProxyResolver`, `LentKind`,
    `PeeringCommitObserver` (and `NoPeeringAutoConfiguration`, deleted 2026-12-23 when peering became always on).
    `peering.exchange` (36) talks to peers and applies what
    arrives; it isn't split by side, since both sides share the client, signing and lookups and the auto-configuration
    builds everything (11 classes would turn public). `peering.exchange.journal` (12) is what was received, as
    `item.ledger` is to items: the eight entries, `JournalEntry`, `JournalStoreReader`/`Writer`,
    `PeeringJournalStore`; `JournalRegisterCoordinator` stays in `exchange`, as `LedgerRegisterCoordinator` stays in
    `item.mutation`. The ArchUnit rule keeps the graph outside `peering` and `configuration.peering` out of
    `exchange`.
25. **`exchange` splits into `outbound` and `inbound`; what runs SQL is a store** (2026-12-23, revising decision 24).
    `exchange` (12) keeps what both sides share; `exchange.outbound` (11) lends; `exchange.inbound` (15) receives,
    with the journal under it as `inbound.journal`, since only receiving writes it. Named for the subject, as the
    tables and records are; not `persistence`, a layer. Every class that runs SQL is a `…Store` and does CRUD only:
    `InboundStates` → `InboundStateStore`, `PeerStates` → `OutboundStateStore`, `PeeringOutbox` →
    `PeeringOutboxStore`, `PeeringContentOutbox` → `PeeringContentOutboxStore`, `InboundRefusals` →
    `InboundRefusalStore`, `PeeringMaintenance` → `PeeringMaintenanceStore`. What they did besides moved out: a peer's
    backoff to `PeerFailure.after`; naming the refused type and publishing problems to a new `InboundRefusalService`;
    queueing a binary link's file to `PeeringTypeLending.sendBinaryLink` (the content outbox is its own bean); the
    maintenance filter to `exchange.PeeringMaintenanceFilter`. All but three of the exchange's classes are public
    (`PeeringCleanup`, `PeeringResponseSigning`, `DeliveryScope` aren't), most because the auto-configuration builds
    them; the ArchUnit rule still keeps the rest of the graph out.
    Then, for the rule that controllers hold no domain logic: what `PeeringReceiverController` did with a delivery
    (applying its messages in order, each in its own transaction; releasing a relationship revoked mid-batch; turning
    failures into refusals) and with a copy's binary's bytes (which are missing; checking them against their
    description) moved to a new `InboundDeliveryService`. The controller authenticates, reads the body and hands off.

26. **Security's settings are under `graph.security.*`, by the package that reads them** (2026-12-23).
    `SecurityProperties` (`graph.security.*`) and `AuthProperties` (`graph.auth.*`) mixed sign-in settings across both,
    and held the secret key with them. Now `security.identity.IdentityProperties`
    (`graph.security.identity.local.enabled`, `…identity.auto-provision.enabled`; `…identity.seed-local-accounts` is
    read by `LocalAccountSeeder`'s and `ProcessGroupSeeder`'s conditions), `security.enforcement.EnforcementProperties`
    (`graph.security.enforcement.open-paths`) and `security.secret.SecretProperties` (`graph.security.secret.key`).
    Each is a component, so applications no longer list one in `@EnableConfigurationProperties`. The test-only
    `graph.security.seed-test-data` is `graph.test.seed-data`: it seeds every area, not security's.

**Renames, done as each class moves:** `OperationsAdminController` → `ChangeLogRetentionController`;
`BinaryAddresses` → `BinaryContentPaths`; `AllowedValue` → `AllowedControlledListValue`; `ProjectionEngine` →
`ItemProjectionEngine`; `EntityReadService` → `ItemReadService`; `EntityWriteService` → `ItemWriteService`; `GroupReconciler` → `ChangesetGroupReconciler`; binary space's binary–binary link classes → `BinaryBinaryLink…` (`BinaryLinkStore`, `…Reader`, `…Writer`, `BinaryLinkRecord`, `BinaryLinkProjectionSpec`, `ProjectedBinaryLink`; plan §5). In step 0:
`ChangesetNotice` → `LiveChange`, `ChangesetNoticeStore` → `LiveChangeAcknowledgementStore`, and the notice methods
into `ChangesetService`. Changes in behavior (the deletions), the split, and typed background work are steps of their
own, before the moves.

## 3. Large packages

The plan calls flat, large packages a sign the structure isn't saying anything (§1). These come out large. They move as they are, and splitting them is decided after the moves, when the classes are easier to survey in place:

| Package | Classes | What's in it | Options |
|---|---:|---|---|
| `configuration.access.lang.predicate` | 43 | One predicate per value type and test | Decided: leave flat, a vocabulary like the schema mutations |
| `configuration.schema.mutation` | 50 | One record per schema change | Leave flat: it's a vocabulary, read as a list, and each name says what it changes |

## 4. The map

### `configuration.schema` (11)

| From | Classes | Note |
|---|---|---|
| `db.partition.schema` | `SchemaChangeBroadcaster`, `SchemaConflictException` |  |
| `db.partition.schema.definition` | `PropertyCardinality`, `PropertyContainerKind`, `PropertyType`, `PropertyUsage` |  |
| `db.partition.schema.event` | `SchemaAppliedEvent`, `SchemaApplyingEvent`, `SchemaCacheRebuilt`, `SchemaChangeEvent`, `SchemaChangeListener` |  |

### `configuration.schema.type` (17)

| From | Classes | Note |
|---|---|---|
| `ai` | `SchemaTools` |  |
| `db.partition.schema` | `BinaryLinkMutationApplier`, `DisplayBinaryCheck`, `ItemMutationApplier`, `LinkMutationApplier`, `PropertyMutationApplier`, `PropertyReferenceCheck`, `PropertyValues`, `SchemaAdminController`, `SchemaController`, `SchemaMutationValidation`, `SchemaService`, `TraitMutationApplier` |  |
| `db.partition.schema.repository` | `SchemaElementStatusStore`, `SchemaElements`, `SchemaStore` |  |
| `sandbox` | `SandboxSchemaController` | sandbox form |

### `configuration.schema.mutation` (50)

| From | Classes | Note |
|---|---|---|
| `db.partition.schema.definition.mutation` | `AddPropertyDefinitionMutation`, `AddPropertyGroupDefinitionMutation`, `ControlledListReference`, `CreateBinaryLinkDefinitionMutation`, `CreateBinaryLinkPerspectiveDefinitionMutation`, `CreateControlledListMutation`, `CreateItemDefinitionMutation`, `CreateLinkDefinitionMutation`, `CreatePerspectiveDefinitionMutation`, `CreatePropertyDefinitionMutation`, `CreatePropertyGroupDefinitionMutation`, `CreateStateMachineMutation`, `CreateStateMutation`, `CreateTraitDefinitionMutation`, `CreateTransitionMutation`, `DefinitionMutation`, `DeleteBinaryLinkDefinitionMutation`, `DeleteControlledListMutation`, `DeleteItemDefinitionMutation`, `DeleteLinkDefinitionMutation`, `DeletePropertyDefinitionMutation`, `DeletePropertyGroupDefinitionMutation`, `DeleteStateMachineMutation`, `DeleteStateMutation`, `DeleteTraitDefinitionMutation`, `DeleteTransitionMutation`, `ExistingControlledListReference`, `ExpectControlledListMutation`, `ExpectItemDefinitionMutation`, `ExpectTraitDefinitionMutation`, `ImplementTraitMutation`, `MovePropertyDefinitionMutation`, `MovePropertyGroupDefinitionMutation`, `NewControlledListReference`, `RemoveTraitMutation`, `ReplaceControlledListMutation`, `RestoreDefinitionMutation`, `SetDisplayBinaryMutation`, `SetPropertyControlledListMutation`, `SetStateMachineLayoutMutation`, `UpdateBinaryLinkPerspectiveDefinitionMutation`, `UpdateControlledListMutation`, `UpdateItemDefinitionMutation`, `UpdatePerspectiveDefinitionMutation`, `UpdatePropertyDefinitionMutation`, `UpdatePropertyGroupDefinitionMutation`, `UpdateStateMachineMutation`, `UpdateStateMutation`, `UpdateTraitDefinitionMutation`, `UpdateTransitionMutation` |  |

### `configuration.schema.view` (7)

| From | Classes | Note |
|---|---|---|
| `db.partition.authorization` | `UserSchemaService` | the schema as one user sees it |
| `db.partition.schema` | `BinarySchemaAdminViews`, `SchemaAdminViewBuilder`, `SchemaContentResolver` |  |
| `db.partition.schema.definition.view` | `DefinedInView`, `SortableFieldView`, `TargetEntityView` |  |

### `configuration.schema.view.admin` (20)

| From | Classes | Note |
|---|---|---|
| `db.partition.schema.definition.view.admin` | `AdminBinaryBinaryLinkPerspectiveView`, `AdminBinaryBinaryLinkView`, `AdminBinaryLinkPerspectiveView`, `AdminBinaryLinkView`, `AdminBinaryTraitView`, `AdminBinaryTypeView`, `AdminControlledListView`, `AdminItemDefinitionView`, `AdminItemLinkPerspectiveView`, `AdminLinkView`, `AdminPropertyDefinitionView`, `AdminPropertyGroupView`, `AdminScalarPropertyDefinitionView`, `AdminSchemaView`, `AdminStateMachineView`, `AdminStateView`, `AdminTraitDefinitionView`, `AdminTransitionView`, `PropertyTypeView`, `TraitRefView` |  |

### `configuration.schema.view.user` (11)

| From | Classes | Note |
|---|---|---|
| `db.partition.schema.definition.view.user` | `CreateBinaryLinkView`, `CreateItemTypeView`, `CreateLinkView`, `CreatePropertyGroupView`, `CreatePropertyView`, `CreateSchemaView`, `ProjectionItemTypeView`, `ProjectionLinkView`, `ProjectionPropertyGroupView`, `ProjectionPropertyView`, `ProjectionSchemaView` |  |

### `configuration.schema.list` (7)

| From | Classes | Note |
|---|---|---|
| `db.partition.schema` | `ControlledListLabels`, `ControlledListMutationApplier`, `ControlledListMutationResult`, `ControlledListService`, `ControlledListValues` |  |
| `db.partition.schema` | `AllowedValue` | renamed AllowedControlledListValue |
| `db.partition.schema.repository` | `ControlledListStore` |  |

### `configuration.schema.state` (4)

| From | Classes | Note |
|---|---|---|
| `db.partition.schema` | `StateMutationApplier`, `TransitionKind`, `Transitions` |  |
| `db.partition.schema.repository` | `TransitionStore` |  |

### `configuration.schema.revision` (9)

| From | Classes | Note |
|---|---|---|
| `db.partition.schema` | `CardinalityRevisions`, `CardinalityRevisionsMade`, `LinkRevisionsMade`, `StructuralDefinitions`, `StructuralRevisions`, `StructuralRevisionsMade` |  |
| `db.partition.schema.repository` | `CardinalityRevisionStore`, `SchemaRevisionStore`, `StructuralRevisionStore` |  |

### `configuration.schema.history` (4)

| From | Classes | Note |
|---|---|---|
| `db.partition.schema` | `RestoreMutationApplier`, `SchemaHistory`, `SchemaRemovals` |  |
| `db.partition.schema.repository` | `SchemaRestoreStore` |  |

### `configuration.schema.binarytype` (16)

| From | Classes | Note |
|---|---|---|
| `db.partition.binary` | `BinarySchemaAdminController` |  |
| `db.partition.binary.schema` | `BinaryLinkPerspective`, `BinaryLinkTables`, `BinaryLinkType`, `BinaryPropertyDefinition`, `BinarySchema`, `BinarySchemaService`, `BinarySchemaStore`, `BinarySchemaStoreReader`, `BinarySchemaStoreWriter`, `BinaryTrait`, `BinaryType`, `BinaryTypeDeclarations`, `BinaryTypeRegistrar`, `BinaryTypeTables`, `CoreBinaryTypes` |  |

### `configuration.access` (4)

| From | Classes | Note |
|---|---|---|
| `changeset` | `ChangesetAccessService` | access as the changeset would have it; its notice methods move into ChangesetService first (step 0) |
| `db.partition.authorization` | `AccessFacts`, `AccessService` |  |
| `sandbox` | `SandboxAccessService` | sandbox form |

### `configuration.access.role` (20)

| From | Classes | Note |
|---|---|---|
| `changeset` | `ChangesetRoleAdminController`, `ChangesetRoleService`, `ChangesetRoleStore`, `ChangesetRoleStoreReader`, `ChangesetRoleStoreWriter`, `ChangesetRoles` | draft |
| `db.partition.authorization` | `HeldRoles`, `RoleAdminController`, `RoleApi`, `RoleChecks`, `RoleCompiler`, `RoleProblemWording`, `RolePropertyLeaves`, `RoleService`, `RoleValidator`, `RoleWarnings` |  |
| `db.partition.authorization.repository` | `Role`, `RoleStore`, `RoleStoreReader`, `RoleStoreWriter` |  |

### `configuration.access.grant` (10)

| From | Classes | Note |
|---|---|---|
| `changeset` | `ChangesetGrantsAdminController` | draft |
| `db.partition.authorization` | `GrantsAdminController`, `GrantsApi` |  |
| `db.partition.authorization.repository` | `CompiledGrant`, `GrantStore`, `GrantStoreReader`, `GrantStoreWriter`, `GrantsView`, `Permission`, `UserGrantsView` |  |

### `configuration.access.group` (11)

| From | Classes | Note |
|---|---|---|
| `changeset` | `ChangesetGroupChange`, `ChangesetGroupStore`, `ChangesetGroupStoreReader`, `ChangesetGroups`, `ChangesetMembershipChange`, `ChangesetUserGroupsAdminController`, `ChangesetUserService` | draft |
| `changeset` | `GroupReconciler` | draft; renamed ChangesetGroupReconciler (draft/live isolation is by name, plan §2.6) |
| `db.partition.authorization` | `DefaultUserGroupInitializer` |  |
| `db.partition.security` | `UserGroupAdminController` |  |
| `db.partition.security.repository` | `UserGroupStore` |  |

### `configuration.access.category` (17)

| From | Classes | Note |
|---|---|---|
| `background` | `CategoryRecalculationStore`, `CategoryRecalculations` | the work goes with its subject |
| `changeset` | `ChangesetCategories`, `ChangesetCategoryAdminController`, `ChangesetCategoryService`, `ChangesetCategoryStore`, `ChangesetCategoryStoreReader`, `ChangesetCategoryStoreWriter` | draft |
| `db.partition.authorization` | `CategoryAdminController`, `ManualCategoryAssignmentService` |  |
| `db.partition.authorization.repository` | `CategoryStore`, `CategoryStoreReader`, `CategoryStoreWriter` |  |
| `mutation` | `CategoryRecalculationController` |  |
| `sandbox` | `SandboxCategories`, `SandboxCategoryStore`, `SandboxCategoryController` | sandbox form; SandboxCategoryController serves the sandbox's own category state |

### `configuration.access.pipeline` (20)

| From | Classes | Note |
|---|---|---|
| `access` | `PipelineEvaluator`, `PipelineSource`, `WatchDerivation` | evaluating a pipeline, and what it watches |
| `changeset` | `ChangesetPipelineAdminController`, `ChangesetPipelineService`, `ChangesetPipelineStore`, `ChangesetPipelineStoreReader`, `ChangesetPipelineStoreWriter`, `ChangesetPipelines` | draft |
| `db.coordinator` | `CategoryPathFinder`, `PipelineCategoryDecisionService`, `PipelineReach`, `PrefetchedFacts` | deciding as an item is mutated |
| `db.partition.authorization` | `CategoryDecisionPipelineAdminController`, `DefaultPipelineInitializer`, `PipelineRefIds`, `PipelineService` |  |
| `db.partition.authorization.repository` | `CategoryDecisionPipelineStore`, `CategoryDecisionPipelineStoreReader`, `CategoryDecisionPipelineStoreWriter` |  |

### `configuration.access.lang` (30)

| From | Classes | Note |
|---|---|---|
| `access` | `ComparisonOperator`, `Condition`, `ConditionGroup`, `Context`, `ContextResolver`, `DateComparisonOperator`, `FactResolver`, `PredicateEvaluator`, `Quantity`, `ReadPaths`, `Self`, `SignalBlock`, `SignalEvaluator`, `StepToItem`, `StepToLink`, `StepToProperty`, `StepToStateMachine` | the condition language: conditions, what they read from, how they're evaluated |
| `access` | `AddCategories`, `CarrierBlock`, `End`, `Filter`, `Gate`, `Pipeline`, `PipelineLayout`, `Point`, `RemoveCategories`, `Route`, `Select`, `SetCategories`, `Start` | the pipeline's shapes: its blocks and routes, and its diagram (decision 22) |

### `configuration.access.lang.predicate` (43)

| From | Classes | Note |
|---|---|---|
| `access` | `BooleanPredicate`, `CountedPredicate`, `DateListIsEmptyPredicate`, `DateListIsNotEmptyPredicate`, `DateListMaxPredicate`, `DateListMinPredicate`, `DateListPredicate`, `DateListSizePredicate`, `DatePredicate`, `EqualsSelfPredicate`, `ExistsPredicate`, `IdentityPredicate`, `IsFalsePredicate`, `IsTruePredicate`, `LinkCountPredicate`, `LinkIsPresentPredicate`, `LinkPredicate`, `NotExistsPredicate`, `NumberListAvgPredicate`, `NumberListIsEmptyPredicate`, `NumberListIsNotEmptyPredicate`, `NumberListMaxPredicate`, `NumberListMinPredicate`, `NumberListPredicate`, `NumberListSizePredicate`, `NumberListSumPredicate`, `NumberPredicate`, `Predicate`, `PresencePredicate`, `StateEqualsPredicate`, `StateMachinePredicate`, `StringEqualsPredicate`, `StringLikePredicate`, `StringListExcludesPredicate`, `StringListIncludesPredicate`, `StringListIsEmptyPredicate`, `StringListIsNotEmptyPredicate`, `StringListPredicate`, `StringListSizePredicate`, `StringNotEqualsPredicate`, `StringPredicate`, `StringStartsWithPredicate`, `TotalityPredicate` |  |

### `configuration.changeset` (23)

| From | Classes | Note |
|---|---|---|
| `changeset` | `ChangesetApplyService`, `ChangesetAttachments`, `ChangesetChangeLog`, `ChangesetChangedVisibility`, `ChangesetCloneService`, `ChangesetController`, `ChangesetExceptionHandler`, `ChangesetIdMap`, `ChangesetReconcileController`, `ChangesetRecord`, `ChangesetScope`, `ChangesetScopeResolver`, `ChangesetStore`, `ChangesetStoreReader`, `ChangesetStoreWriter`, `ChangesetTopics`, `ChangesetWebConfig`, `OverrideReason`, `OverrideResolution` |  |
| `changeset` | `ChangesetService` | gains the notice methods in step 0: unacknowledgedLiveChanges, acknowledgeLiveChanges, and copying them into a clone |
| `changeset` | `ChangesetNotice`, `ChangesetNoticeStore` | renamed LiveChange and LiveChangeAcknowledgementStore in step 0 |
| `changeset` | `ChangesetImpactService` | a report on the changeset as a whole |

### `configuration.changelog` (6)

| From | Classes | Note |
|---|---|---|
| `db.partition.changelog` | `ChangeEntries`, `ChangeLog`, `ChangeLogConfiguration`, `ChangeLogRetention` |  |
| `db.partition.changelog` | `OperationsAdminController` | renamed ChangeLogRetentionController: its only job is the log's retention |
| `db.partition.changelog` | `AccessChangedVisibility` | the event the change log publishes |

### `configuration.sandbox` (12)

| From | Classes | Note |
|---|---|---|
| `sandbox` | `SandboxChangesetAttachments`, `SandboxController`, `SandboxExceptionHandler`, `SandboxParticipantRecord`, `SandboxRecord`, `SandboxScope`, `SandboxScopeResolver`, `SandboxService`, `SandboxStore`, `SandboxStoreReader`, `SandboxStoreWriter`, `SandboxWebConfig` |  |

### `security.identity.user` (7)

| From | Classes | Note |
|---|---|---|
| `db.partition.security` | `AccountController`, `PersonalAccessTokenController`, `PersonalAccessTokenService`, `UserAdminController`, `UserService` |  |
| `db.partition.security.repository` | `UserAccessCache`, `UserStore` |  |

### `security.identity.principal` (5)

| From | Classes | Note |
|---|---|---|
| `principal` | `ExternalPrincipalResolver`, `InternalPrincipalResolver`, `NtrlocPrincipal`, `NtrlocPrincipalHolder`, `PrincipalResolverImpl` | the user as they act right now; its own package keeps NtrlocPrincipal's constructor package-private. TestPrincipals (src/test) moves to the matching test package |

### `security.identity.signin` (21)

| From | Classes | Note |
|---|---|---|
| `db.partition.security` | `ExternalUserProvisioner`, `LocalAccountSeeder`, `LocalAuthenticationProvider` |  |
| `db.partition.security` | `SecurityProperties` | moves as it is; folding it into AuthProperties would rename its settings (plan §4) |
| `db.partition.security.repository` | `LdapConfigurationStore`, `OidcProviderStore`, `SamlProviderStore` |  |
| `security` | `AuthProperties`, `LdapConfigurationController`, `LdapConfigurationService`, `LoginController`, `NtrlocLdapAuthenticationProvider`, `NtrlocOidcUser`, `NtrlocOidcUserService`, `NtrlocSamlResponseConverter`, `OidcProviderController`, `OidcProviderService`, `ProviderRegistrationIds`, `SamlCertificates`, `SamlProviderController`, `SamlProviderService` |  |

### `security.enforcement` (3)

| From | Classes | Note |
|---|---|---|
| `security` | `CsrfController` | dead while CSRF protection is off (known-issues); deleted, or made real here |
| `security` | `MethodSecurityConfig`, `SecurityConfig` | the gates every request and service call passes |

### `security.secret` (2)

| From | Classes | Note |
|---|---|---|
| `security` | `SecretCipher` | package-private behind SecretStore |
| (new, step 6) | `SecretStore` | every secret ntrloc keeps; owners hold a secret's id (plan §6.4) |

### `inventory.lang` (9)

| From | Classes | Note |
|---|---|---|
| `projection` | `AndPredicate`, `NotPredicate`, `Operator`, `OrPredicate`, `Predicate`, `PropertyExistencePredicate`, `PropertyValuePredicate`, `StateValuePredicate` | the filter language both kinds take, and transition guards use |
| `projection` | `PredicateEvaluator` | the language evaluated in memory (transition guards); RegisterStore.compile is its SQL side |

### `inventory.item` (19)

| From | Classes | Note |
|---|---|---|
| `db.partition.register` | `AttachableBinariesQuery`, `BinaryLinkQuery`, `BinaryLinkRegister`, `BinaryLinkRegisterReader`, `BinaryLinkRegisterRecord`, `BinaryLinkRegisterWriter`, `CategorySource`, `LinkedItemsQuery`, `RegisterLinkEndpoint`, `RegisterStore`, `RegisterStoreReader`, `RegisterStoreWriter`, `StagingContext`, `WithheldItems` |  |
| `db.partition.register` | `CollectionProjectionResult`, `ExplicitProjection`, `RegisterQueryExecutor` | the register's own SQL for a resolved projection, and its raw output (rationalization §2 rule 6) |
| `db.partition.register.event` | `ItemBinaryLinkEvent`, `ItemBinaryLinkListener` |  |

### `inventory.item.projection` (14)

| From | Classes | Note |
|---|---|---|
| `ai` | `ProjectionTools` |  |
| `db` | `DisplayBinaries`, `ItemBinaries`, `ItemBinaryLinkEdit`, `ItemEditReader`, `ItemLinkCountEdit`, `ProjectedUserInfoEnricher`, `ProxyProjection` |  |
| `db` | `EntityReadService` | renamed ItemReadService |
| `db` | `ItemBinaryContentController` | content through the item and link holding it, with their rights (ItemReadService.binaryContent) |
| `db` | `BinaryAddresses` | renamed BinaryContentPaths: builds the paths a binary's content is fetched from, through the item and link holding it |
| `projection` | `ProjectionController` |  |
| `projection` | `ProjectionEngine` | renamed ItemProjectionEngine |
| `sandbox` | `SandboxProjectionController` | sandbox form |

### `inventory.item.projection.lang` (26)

What's asked (specs, facet filters) and what comes back (results, projected shapes, the edit view) (decision 21).

| From | Classes | Note |
|---|---|---|
| `projection` | `AttachableBinariesResult`, `AttachableBinariesSpec`, `AvailableTransition`, `CollectionProjectionSpec`, `DateRangeFacetFilter`, `DisplayBinary`, `FacetBucket`, `FacetFilter`, `ItemBinaryLinkProjectionSpec`, `ItemEdit`, `ItemProjectionSpec`, `LinkProjectionSpec`, `LinkedItemsResult`, `LinkedItemsSpec`, `ProjectedConformance`, `ProjectedItem`, `ProjectedItemBinaryLink`, `ProjectedItemPermissions`, `ProjectedItemState`, `ProjectedLink`, `ProjectedProxy`, `ProjectionResult`, `ProjectionSpec`, `RangeFacetFilter`, `TermsFacetFilter`, `UserInfo` |  |

### `inventory.item.mutation` (19)

| From | Classes | Note |
|---|---|---|
| `ai` | `MutationTools` |  |
| `db` | `ItemController` |  |
| `db` | `EntityWriteService` | renamed ItemWriteService |
| `db.coordinator` | `ItemCardinality`, `ItemDeleteCascadeExpander`, `ItemRevisions`, `LedgerRegisterCoordinator`, `LedgerRegisterCoordinatorImpl`, `LinkRevisions`, `NoOpMutationFilter` |  |
| `mutation` | `BinaryLinkMutations`, `ItemLinkEndpointResolver`, `MutationController`, `MutationGuide`, `MutationRequestProcessor`, `MutationValidationException`, `PropertyScope`, `PropertyValidator`, `StateTransitionMutationAdvisor` |  |

### `inventory.item.mutation.lang` (27)

What a caller sends, what each change came to, and the answer to each call (decision 20).

| From | Classes | Note |
|---|---|---|
| `mutation` | `AbortResponse`, `BinaryLinkCreateMutation`, `BinaryLinkDeleteMutation`, `BinaryLinkMutation`, `BinaryLinkMutationResult`, `BinaryLinkUpdateMutation`, `CommitResponse`, `ExistingItemReference`, `ItemCreateMutation`, `ItemDeleteMutation`, `ItemLinkCreateMutation`, `ItemLinkDeleteMutation`, `ItemLinkMutation`, `ItemLinkMutationResult`, `ItemLinkUpdateMutation`, `ItemMutation`, `ItemMutationResult`, `ItemReference`, `ItemUpdateMutation`, `MutationErrorResponse`, `MutationOperation`, `MutationRequest`, `MutationResponse`, `NewItemReference`, `StateTransitionRequest`, `ValidationError` | item–binary link mutations are item mutations: those links live in the item register |
| `mutation` | `MutationValidation` | renamed MutationValidationResponse: the answer to /api/mutation/validate |

### `inventory.item.ledger` (21)

| From | Classes | Note |
|---|---|---|
| `db` | `LedgerPropertyHistoryController`, `LedgerPropertyHistoryService` |  |
| `db.partition.ledger` | `BinaryLinkCreateEntry`, `BinaryLinkDeleteEntry`, `BinaryLinkUpdateEntry`, `CategoryAttribution`, `Conformance`, `ItemCreateEntry`, `ItemDeleteEntry`, `ItemLinkCreateEntry`, `ItemLinkDeleteEntry`, `ItemLinkEndpoint`, `ItemLinkUpdateEntry`, `ItemUpdateEntry`, `LedgerEntry`, `LedgerEntryRecord`, `LedgerStore`, `LedgerStoreReader`, `LedgerStoreWriter`, `ManuallyAppliedCategory`, `PipelineAppliedCategory` |  |

### `inventory.item.conformance` (16)

| From | Classes | Note |
|---|---|---|
| `background` | `CardinalityPromotionStore`, `CardinalityPromotions`, `ConformancePromotionStore`, `ConformancePromotions`, `LinkConformancePromotionStore`, `LinkConformancePromotions` | the work goes with its subject; each kind provides a BackgroundWorkSource |
| `db` | `ConformanceAdminController`, `PropertiesInUseChanged`, `PropertiesInUseService`, `RevisionsInUseChanged`, `RevisionsInUseService` |  |
| `db.partition.register` | `ConformanceRegister`, `LinkConformanceRegister`, `PropertiesInUseStore`, `RevisionsInUseStore` |  |
| `transition` | `TransitionAdminController`, `TransitionProgress`, `TransitionSampleStore`, `TransitionSampler` | open transitions' progress: counting the items still in each one's way; TransitionSampler is a BackgroundWorkSource |

### `inventory.binary` (26)

| From | Classes | Note |
|---|---|---|
| `db.partition.binary` | `BinaryReadService`, `BinaryWriteService` | binary space's interface: no rights applied, callers hand it only binaries they may reach |
| `db.partition.binary` | `BinaryContentStream`, `BinaryController`, `BinaryDynamicPropertyRegistrar`, `BinaryLinkRecord`, `BinaryLinkStore`, `BinaryLinkStoreReader`, `BinaryLinkStoreWriter`, `BinaryProvenance`, `BinaryRecord`, `BinaryResponses`, `BinaryStore`, `BinaryStoreReader`, `BinaryStoreWriter`, `BinaryUploadMultipartEnvironmentPostProcessor`, `ContentTypeDetector`, `DiscoveredBinaryProperty` |  |
| `db.partition.binary` | `BinaryProjectionRecords`, `BinaryQueryExecutor`, `ExplicitBinaryProjection` | the binary register's own SQL for a resolved projection, and its raw output: as in inventory.item |
| `db.partition.binary.event` | `BinaryContentEvent`, `BinaryContentListener`, `BinaryDescribed`, `BinaryLinked`, `BinaryUnlinked` |  |

### `inventory.binary.projection` (9)

| From | Classes | Note |
|---|---|---|
| `db.partition.binary` | `BinaryAssembly`, `BinaryConditions`, `BinaryLinkProjectionSpec`, `BinaryProjectionEngine`, `BinaryProjectionResult`, `BinaryProjectionSpec`, `ProjectedBinary`, `ProjectedBinaryLink`, `ProjectedBinaryProvenance` | BinaryProjectionEngine becomes public (BinaryReadService uses it). BinaryStore reads ProjectedBinary.EXTRACTED / CALCULATED: those constants move to BinaryRecord, so the root doesn't use projection |

### `inventory.binary.storage` (5)

| From | Classes | Note |
|---|---|---|
| `db.partition.binary.storage` | `BinaryContentInfo`, `BinaryStorageAdapter`, `BinaryStorageAdapterConfiguration`, `HashingBinaryDataWriter` |  |
| `db.partition.binary.storage.impl` | `BlockDeviceBinaryStorageAdapter` |  |

### `process` (11)

| From | Classes | Note |
|---|---|---|
| `ai` | `ProcessTools` |  |
| `db.partition.process` | `FlowableRefusals`, `ProcessAccessible`, `ProcessAccessibleBeansMap`, `ProcessAdminController`, `ProcessDefinitionCaches`, `ProcessGroupSeeder`, `ProcessGroupStore`, `ProcessRunAsUserListener`, `ShortIdGenerator`, `WorkflowReferenceScanner` |  |

### `process.task` (4)

| From | Classes | Note |
|---|---|---|
| `db.partition.process` | `TaskAdminController`, `TaskEventBroadcaster`, `TaskEventListener`, `TaskViewAssembler` |  |

### `process.dmn` (7)

| From | Classes | Note |
|---|---|---|
| `db.partition.process.dmn` | `DecisionAdminController`, `DmnEngineConfig` |  |
| `db.partition.process.dmn.persistence` | `AbstractDecisionDataManager`, `DecisionDataManagerImpl`, `DecisionDeploymentDataManagerImpl`, `DecisionResourceDataManagerImpl`, `HistoricDecisionExecutionDataManagerImpl` |  |

### `process.script` (4)

| From | Classes | Note |
|---|---|---|
| `db.partition.process.script` | `ImportingFlowableScriptEngine`, `ImportingGroovyScriptEngineFactory`, `ProcessScriptEngineFactory`, `ProcessScriptProperties` |  |

### `process.engine` (29)

| From | Classes | Note |
|---|---|---|
| `db.partition.process` | `ProcessEngineConfig` |  |
| `db.partition.process.persistence` | `AbstractJobDataManager`, `AbstractProcessDataManager`, `ActivityInstanceDataManagerImpl`, `ByteArrayDataManagerImpl`, `DeadLetterJobDataManagerImpl`, `DeploymentDataManagerImpl`, `EventSubscriptionDataManagerImpl`, `EventSubscriptionServiceConfigurator`, `ExecutionDataManagerImpl`, `ExternalWorkerJobDataManagerImpl`, `HistoryJobDataManagerImpl`, `IdentityLinkDataManagerImpl`, `IdentityLinkServiceConfigurator`, `JobDataManagerImpl`, `JobServiceConfigurator`, `ModelDataManagerImpl`, `ProcessDefinitionDataManagerImpl`, `ProcessDefinitionInfoDataManagerImpl`, `ProcessSession`, `ProcessSessionFactory`, `PropertyDataManagerImpl`, `ResourceDataManagerImpl`, `SuspendedJobDataManagerImpl`, `TaskDataManagerImpl`, `TaskServiceConfigurator`, `TimerJobDataManagerImpl`, `VariableInstanceDataManagerImpl`, `VariableServiceConfigurator` |  |

### `peering` (59 at the moves; now 55 — decisions 23–25)

The notes say which side runs each class. Since decision 23, the relationship classes are `configuration.peering`'s; since decision 24, everything but `peering`'s face (`ForeignOrigin`, `PeeringOrigins`, `ProxyResolver`, `LentKind`, `PeeringCommitObserver`, `NoPeeringAutoConfiguration`) is in `peering.exchange`, then split into `exchange.outbound` and `exchange.inbound` (decision 25), the journal's classes and `PeeringJournalStore` in `exchange.inbound.journal`. The classes below keep the names they had at the moves; decision 25 renames the stores.

| From | Classes | Note |
|---|---|---|
| `peering` | `NoPeeringAutoConfiguration`, `package-info` |  |
| `org.ntrloc.peering` | `Delivery`, `PeeringAutoConfiguration`, `PeeringClient`, `PeeringException`, `PeeringProblems`, `PeeringProperties` | shared by both sides |
| `org.ntrloc.peering` | `InboundRelationships`, `OutboundRelationships`, `PeerPrincipals`, `PeeringAdminController`, `PeeringAdminViews`, `PeeringRelationshipStore`, `PeeringResponseSigning`, `RequestSigning` | relationship |
| `org.ntrloc.peering` | `PeeringCleanup`, `PeeringMaintenance` | relationship: taking peering down here; tidying finished relationships |
| `peering` | `PeeringCommitObserver` | lending: hears every change, to queue it for peers |
| `org.ntrloc.peering` | `DeliveryScope`, `LentDefinitions`, `PeeringContentOutbox`, `PeeringDispatcher`, `PeeringOutbox`, `PeeringOutboxObserver`, `PeeringTypeLending`, `Transfers` | lending |
| `org.ntrloc.peering` | `PeerFailure`, `PeerStates` | lending: a peer's state as the source sees it |
| `org.ntrloc.peering` | `PeeringLookups` | lending: the source answering a target's lookups |
| `db.coordinator` | `JournalRegisterCoordinator`, `JournalRegisterCoordinatorImpl` | receiving: writes received proxies into the register |
| `db.partition.journal` | `BinaryLinkReceived`, `BinaryLinkRemoved`, `JournalEntry`, `JournalStoreReader`, `JournalStoreWriter`, `LinkReceived`, `LinkRemoved`, `ProxyReceived`, `ProxyReclaimed`, `ProxyReleased`, `ProxyUpdated` | receiving |
| `peering` | `ForeignOrigin`, `PeeringOriginWriter`, `PeeringOrigins`, `ProxyReceiver`, `ProxyResolver` | receiving |
| `peering` | `LentBinaryLink`, `LentKind`, `LentNameTakenException` | receiving: how a lent type is held here, as received |
| `peering` | `LentSchemaGuard` | receiving: stops admins here editing schema lent to this domain |
| `org.ntrloc.peering` | `HeldCopies`, `InboundRefusals`, `PeeringJournalStore`, `PeeringOriginStore`, `PeeringProxyResolver`, `PeeringReceiverController` | receiving |
| `org.ntrloc.peering` | `PeeringBinaryController` | receiving: fetches a display binary from the source and passes it on |

### `runtime.background` (4, plus 2 new)

| From | Classes | Note |
|---|---|---|
| `background` | `BackgroundTask`, `BackgroundWorkController`, `BackgroundWorkVisibility`, `BackgroundWorker` | the controller collects from every BackgroundWorkSource (step 0) |
| (new, step 0) | `BackgroundWorkSource`, `BackgroundWorkStatus` | each area's source returns records implementing BackgroundWorkStatus |

### `runtime.problem` (9)

| From | Classes | Note |
|---|---|---|
| `problems` | `AreaFailed`, `OperationalProblem`, `OperationalProblems`, `OperationalProblemsController`, `OperationalProblemsService`, `ProblemAction`, `ProblemView`, `ProblemsChanged`, `package-info` |  |

### `runtime.cluster` (7)

| From | Classes | Note |
|---|---|---|
| `cluster` | `ClusterAutoConfiguration`, `ClusterConfigurationFactory`, `ClusterJoinReaction`, `ClusterService`, `ClusterSessionConfiguration`, `ForwardedHeadersEnvironmentPostProcessor` |  |
| `cluster.impl` | `ClusterServiceImpl` |  |

### `runtime.cluster.config` (6)

| From | Classes | Note |
|---|---|---|
| `cluster.config` | `AbstractClusterConfiguration`, `AwsClusterConfigurationFactory`, `KubernetesClusterConfigurationFactory`, `MulticastClusterConfigurationFactory`, `StandaloneClusterConfigurationFactory`, `TcpIpClusterConfigurationFactory` |  |

### `runtime.event` (7)

| From | Classes | Note |
|---|---|---|
| `events` | `ClusterEvent`, `ClusterEventBroadcaster`, `ClusterEventController`, `ClusterEventVisibility`, `ClusterEventVisibilityRegistry`, `DatabaseReplacedEvent`, `SseEmitterRegistry` |  |

### `runtime.error` (5)

| From | Classes | Note |
|---|---|---|
| `db` | `ApiExceptionHandler` |  |
| `errors` | `ErrorPageController`, `ErrorResponses`, `FailureReasons`, `RequestTraceFilter` |  |

### `runtime.mcp` (4)

| From | Classes | Note |
|---|---|---|
| `ai` | `McpPrincipalResolverAdapter`, `McpSseTransportContextConfig`, `McpStreamableTransportContextConfig`, `McpTransportContextConfig` |  |

### `runtime.telemetry` (1)

| From | Classes | Note |
|---|---|---|
| `org.ntrloc.telemetry` | `NtrlocTelemetryEnvironmentPostProcessor` |  |

### `runtime.startup` (1)

| From | Classes | Note |
|---|---|---|
| `domain` | `DomainInitializer` |  |

### `sql` (5)

| From | Classes | Note |
|---|---|---|
| `db.partition.query` | `Comparison`, `JsonbProperties`, `Page`, `SqlFragment`, `ValueType` |  |

### `ui` (11)

| From | Classes | Note |
|---|---|---|
| `branding` | `BrandingController` (reads `runtime.startup.SystemIdentity`) |  |
| `org.ntrloc.ui.hosting` | `AdminUiExtensionController`, `AdminUiExtensionDescriptor`, `AdminUiExtensionScanner`, `MountBasePathResourceTransformer`, `MountWelcomePageFilter`, `SpaFallbackResourceResolver`, `UiHostingConfiguration`, `UiHostingProperties` |  |

### Leaving production code: to `src/test` (2)

| From | Classes | Note |
|---|---|---|
| `db.partition.authorization.repository` | `AuthorizationTestDataInitializer` | runs only when graph.security.seed-test-data is true, which only the tests set; the runtimes' "seed-test-data: false" lines go |
| `db.partition.process` | `HelloWorldDelegate` | with processes/hello-world.bpmn20.xml and decisions/approval-decision.dmn: test fixtures four process tests use |

### Leaving: deleted or replaced (2)

| From | Classes | Note |
|---|---|---|
| `(graph)` | `TestController` | deleted, with SecurityConfig's "/public" permit: debugging endpoints left from setting up sign-in |
| `background` | `SandboxWorkReport` | replaced by SandboxCategories' BackgroundWorkSource, whose statuses carry the sandbox as their scope |

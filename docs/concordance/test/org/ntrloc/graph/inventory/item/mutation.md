# org.ntrloc.graph.inventory.item.mutation (tests)

Comments moved out of this package's code: the originals of what was cut or reworded there, and pointers into the
design documents. See [the concordance README](../../../../../../README.md).

## BinaryLinkMutationIntegrationTest

### `BinaryLinkMutationIntegrationTest`

References: docs/ntrloc-binary-space-plan.md §5.3

## CoordinatorTestDomainInitializer

### `CoordinatorTestDomainInitializer`

Runs once, self-triggered like every other DomainInitializer (see that interface's class
comment for why ApplicationRunner, not @PostConstruct), before any coordinator/mutation test
reads its fixture ids. Everything goes through SchemaService.applyMutations() -- the same API
the admin UI's schema editor uses -- rather than the lower-level SchemaStore, so
RegisterStore's reaction to SchemaChangeEvent creates the per-item-type/per-link-type
register tables exactly the way it would for a live admin edit. One consequence: an item type
can never share a literal property with another item type (never legal in this schema model,
just different properties that happen to share a name/label) -- Product and Contributor each get
their own separate "name" property here, not one shared id.

### `CoordinatorTestDomainInitializer#removeAutoCreatedPipelines()`

DefaultPipelineInitializer (see its own class comment) auto-creates a default pipeline for every
item type the moment it exists, including productTypeId/contributorTypeId above -- call this
from a test's own @BeforeEach before it creates its own pipeline against either, restoring the
pristine, pipeline-less item type those tests were already written to assume. Idempotent (and
cheap) past the first call: once a test's own pipeline replaces the auto-created one, there's
nothing left for a later call to find.

## CreateUnderCreatorRolesIntegrationTest

### `CreateUnderCreatorRolesIntegrationTest`

References: docs/ntrloc-roles-plan.md B.2, notes §35.1, §37.4

### `CreateUnderCreatorRolesIntegrationTest#coversAndProducts()`

References: notes §36

### `CreateUnderCreatorRolesIntegrationTest#rolesArentCombined()`

References: notes §37.3

## DeleteRespectsLinkMinimumsIntegrationTest

### `DeleteRespectsLinkMinimumsIntegrationTest`

References: docs/ntrloc-roles-plan.md B.5, notes §40.4

## DeprecatedPropertyIntegrationTest

### `DeprecatedPropertyIntegrationTest`

References: docs/ntrloc-schema-evolution-plan.md step 3.2

## EditUnderEditorRolesIntegrationTest

### `EditUnderEditorRolesIntegrationTest`

References: docs/ntrloc-roles-plan.md B.3

### `EditUnderEditorRolesIntegrationTest#rolesArentCombined()`

References: notes §46.5

## GuidedAssemblyIntegrationTest

### `GuidedAssemblyIntegrationTest`

References: notes §50

### `GuidedAssemblyIntegrationTest#creatingAProductNoneOfYourRolesSee_isReady_butWarned_withTheLinkToItToo()`

References: roles plan E.1

### `GuidedAssemblyIntegrationTest#anEditOutsideTheRolesAllowedValues_isToldWhichValuesItAllows()`

References: roles plan E.3

## ItemRevisionWriteIntegrationTest

### `ItemRevisionWriteIntegrationTest`

References: docs/ntrloc-schema-evolution-plan.md step 2.3

## LedgerRegisterCoordinatorIntegrationTest

### `LedgerRegisterCoordinatorIntegrationTest#projectingThroughAnExistingLink_showsTheLinkedItemsOldCommittedPropertiesNotAConcurrentUnrelatedTransactionsStagedUpdate()`

Foundational guarantee, not previously covered: an ordinary projection, outside any
transaction, must only ever present COMMITTED data -- including for a LINKED item, not just
the item being projected directly. The most adversarial case RegisterStore's link query
allows for: an existing, already-committed link to an item that's independently had a *new*
update staged (prepared, never committed) in a separate transaction. If the guarantee held
only by accident -- relying on the link-perspective repoint happening at commit time rather
than stage time, rather than on an explicit state check -- this is exactly the case that
would expose it.

## LinkRevisionIntegrationTest

### `LinkRevisionIntegrationTest`

References: docs/ntrloc-schema-evolution-plan.md step 4.1

## LinksFromEitherSideIntegrationTest

### `LinksFromEitherSideIntegrationTest`

References: docs/ntrloc-roles-plan.md B.4, notes §40.3

### `LinksFromEitherSideIntegrationTest#withoutARoleIncludingEitherLinkList_nothingChanges()`

References: notes §35.3

## MutationRequestProcessorIntegrationTest

### `MutationRequestProcessorIntegrationTest`

Covers MutationRequestProcessor's remaining uncovered surface directly (bean-level, not via
MutationController's HTTP layer) -- MutationControllerIntegrationTest already exercises the
item-create/update/delete and link-create happy/error paths extensively; this class targets
specifically what jacoco showed as still uncovered: a null items/links request, a null
principal, the ItemLinkUpdateMutation/ItemLinkDeleteMutation top-level dispatch, an unknown perspective
name, resolveLinkTypeId's "no common link" branch (not reachable via
CoordinatorTestDomainInitializer's single-link fixture -- see
MutationRequestProcessorTestDomainInitializer's own comment for why a second fixture was
needed), the null-properties and null-property-value ("clear this property") branches, and the
INTEGER/DATETIME validateScalar branches (CoordinatorTestDomainInitializer only has
STRING/DATE properties).

### `MutationRequestProcessorIntegrationTest#nullPrincipal_isRejectedBeforeTheMethodBodyRuns()`

Was nullPrincipal_isAcceptedAndAttributesNothing_attributionIsBestEffortNotRequired: process()
used to tolerate a null principal, treating an unresolvable caller as a displayable ledger
state rather than a reason to refuse. SEV-0 lockdown (see
docs/ntrloc-principal-enforcement-plan.md, Part C) decided there is no legitimate anonymous
mutation -- process() now demands a real principal via @PreAuthorize, enforced by Spring,
not a scattered null-check. AuthorizationDeniedException, not NullPointerException, is what
proves the guard fired before the method body ever ran.

### `MutationRequestProcessorIntegrationTest#itemCreateMutation_missingARequiredProperty_reportsAValidationErrorNamingIt()`

--- Required properties (PropertyUsage.REQUIRED) ---

Covers creation-time (missing-at-create), update-time explicit-null, and update-time
retroactive (became REQUIRED after the item was created) enforcement, all in
MutationRequestProcessor. Each item type is a fresh, UUID-suffixed one defined inline, not a
shared fixture -- CoordinatorTestDomainInitializer and MutationRequestProcessorTestDomainInitializer
both hardcode every property OPTIONAL and are relied on elsewhere to accept Map.of(); a
REQUIRED property on either would break those.

### `MutationRequestProcessorIntegrationTest.FreshLinkFixture`

--- Required link properties (mirrors the item-side sections above) ---

A fresh link type between two fresh, UUID-suffixed item types, defined inline per test -- the
shared fixtures' own link (CoordinatorTestDomainInitializer's C/D link) has every property
OPTIONAL and is relied on elsewhere to accept Map.of()/arbitrary values, same reasoning as the
item-side sections' own fixture note.

### `MutationRequestProcessorIntegrationTest#createCardinalityTestItemType()`

--- Property cardinality (PropertyCardinality.SINGLE/LIST/SET) ---

A value's shape has to match its property's declared cardinality -- a LIST/SET property
expects a JSON array, a SINGLE property expects a bare scalar -- regardless of whether the
mutation is a create or an update, since both resolve through the same
resolvePropertyIds/validatePropertyValue path. Each item/link type here is a fresh,
UUID-suffixed one defined inline, not a shared fixture, same reasoning as the
required sections above.

### `MutationRequestProcessorIntegrationTest#createControlledList(String[])`

--- Controlled-list-backed property values ---

A property pointing at a controlled list (AdminPropertyDefinitionView.controlledListId()) can
only ever be set to one of that list's own values. Not yet enforced anywhere -- the schema
records which list a property is backed by, but nothing in MutationRequestProcessor reads it
today, so these are written TDD-first against the intended behavior (fail red until that
enforcement exists), the same approach the required sections above used. Checked
per scalar value, so it applies identically whether the property's cardinality is SINGLE (the
value itself) or LIST/SET (each element) -- covering all three the same way the cardinality
section above did. Each item/link type here is a fresh, UUID-suffixed one defined inline, not
a shared fixture, same reasoning as the sections above.

### `MutationRequestProcessorIntegrationTest.CardinalityLinkSchema`

--- Link perspective cardinality (minCardinality/maxCardinality) ---

Not yet enforced anywhere -- CreatePerspectiveDefinitionMutation records min/maxCardinality
and NoOpMutationFilter reads maxCardinality for its own, unrelated to-one dedup special case,
but nothing in MutationRequestProcessor checks a link's actual count against either bound, so
these are written TDD-first against the intended behavior (fail red until that enforcement
exists). Each schema here is a fresh pair of UUID-suffixed item types joined by one fresh
link, with the cardinality bound under test on side A's own perspective only -- side B's is
left unconstrained (0, null) so a test only ever exercises the one bound it names.

### `MutationRequestProcessorIntegrationTest#linkCreateMutation_perspectiveDeclaredOnASupertype_isUsableByASubtypeInstance()`

Phase 2: confirms a link perspective declared on a supertype is usable by a subtype
instance -- researched and expected to already work with zero production-code changes,
since resolveEndpoint looks up perspectives via AdminItemDefinitionView.links(), which
SchemaViewBuilder.effectiveLinksAdmin already walks the supertype chain to build (Phase 1).
This test is the actual proof, not an assumption.

### `MutationRequestProcessorIntegrationTest#itemCreateMutation_byAUserLackingItemTypeCreatePermission_reportsAValidationError()`

--- Item-create permission (item-type:create) ---

Independent of item-type:read (SchemaServiceIntegrationTest's own schema-view test) -- a user
can see a type exists without being allowed to create instances of it, and vice versa. A null
principal fails closed, same as one with no grants at all -- see this class's own doc comment.

### `MutationRequestProcessorIntegrationTest#perspectiveIdFor(UUID, String)`

References: docs/ntrloc-roles-plan.md B.4

### `MutationRequestProcessorIntegrationTest#linkDeleteMutation_toAnItemTheUserCantSee_reportsAValidationError()`

References: docs/ntrloc-roles-plan.md B.4

### `MutationRequestProcessorIntegrationTest#createFreshLinkTypeWithProperty(String)`

References: docs/ntrloc-roles-plan.md B.4

## MutationRequestProcessorTestDomainInitializer

### `MutationRequestProcessorTestDomainInitializer`

Dedicated fixture for MutationRequestProcessorIntegrationTest -- kept separate from
CoordinatorTestDomainInitializer since it needs two things that fixture doesn't have:

 - A property of every scalar type MutationRequestProcessor's validateScalar() switches on
   (CoordinatorTestDomainInitializer only has STRING/DATE), to reach the
   INTEGER/DECIMAL/DATETIME branches.
 - A link between A and B (link1), plus a disjoint item type C with its own self-contained link
   (link3, sharing no perspective name with A/B at all) to reach resolveLinkTypeId's "no common
   link" branch.

### `MutationRequestProcessorTestDomainInitializer#initSchema(SchemaService)`
At `schemaService.applyMutations(List.of(new CreateLinkDefinitionMutation(List.of(), List.of(`

link3: connects C and D, sharing no perspective name with A/B's link1 at all -- connecting
A.toB to C.onlyC has zero candidate link types in common. Deliberately two distinct item
types rather than a self-link on C, purely to keep this fixture's naming simple --
self-links are supported (see SelfLinkIntegrationTest).

link3 carries the property-group test coverage: a group
"linkExtra" whose leaf name ("nested") deliberately collides with MutReqProcA's own
"extra.nested" leaf -- same group-scoped-resolution proof, now crossing the item/link
boundary.

## MutationToolsIntegrationTest

### `MutationToolsIntegrationTest`

Proves the whole MCP-tool-dispatch path for this write tool, end to end -- same motivation as
ProjectionToolsIntegrationTest (see its own comment); zero tests existed for any of the four
MCP tool services before Part C of docs/ntrloc-principal-enforcement-plan.md. Called as a real
autowired Spring bean, same reasoning as that class.

### `MutationToolsIntegrationTest#executeMutation_withNoAuthorizationHeader_isRejected()`

Unlike ProjectionTools (which has always refused an unresolvable caller), this used to be
the one real gap Part C found: executeMutation would resolve a null principal and pass it
straight into itemWriteService.mutate(...) with no check of its own, relying on mutate()'s own
(then-tolerant) handling. mutate() now demands a real principal via @PreAuthorize, so this
either needed its own explicit guard (added) or would otherwise surface as an
AuthorizationDeniedException from deep inside ItemWriteService instead of a clean 401 at the
tool boundary -- asserting ResponseStatusException here is what proves the explicit guard
added to MutationTools itself is the one actually firing, not just mutate()'s.

## NoOpMutationFilterIntegrationTest

### `NoOpMutationFilterIntegrationTest`

Covers NoOpMutationFilter: a mutation describes a desired state, and a request that asks for
exactly the state the system is already in must produce zero ledger rows, not a pointless one.
Every test counts ledger_entry rows directly (not just checking the end state looks right) --
the point being tested is specifically "nothing was recorded", which the end state alone can't
distinguish from "recorded redundantly but harmlessly".

## RequiredOnCreateIntegrationTest

### `RequiredOnCreateIntegrationTest`

References: docs/ntrloc-schema-evolution-plan.md step 3.1

## SelfLinkIntegrationTest

### `SelfLinkIntegrationTest`

Covers the family-tree scenario that motivated dropping schema_item_item_link_perspective's old
UNIQUE(entity_id, link_definition_id): Alice is the mother of Bob and Charlie (a self-link with two
differently-named perspectives on Person), and Bob and Charlie are siblings of each other (a
symmetric self-link: one perspective on Person, which both siblings share). Also covers
SchemaMutationValidation.requirePerspectiveNameAvailable: a perspective name appears once per item
type, so a link's two sides can't share one -- that's a symmetric link.

## SelfLinkTestDomainInitializer

### `SelfLinkTestDomainInitializer`

Dedicated fixture for SelfLinkIntegrationTest -- a Person item type linked to itself two ways,
the two shapes a same-type self-link can take: a "mother"/"children" link (two distinctly-named
perspectives on the same entity) and a symmetric "sibling" link (one perspective, which both
siblings share). See LinkMutationApplier and
SchemaMutationValidation.requireConsistentPerspectiveTarget for what makes both possible now
that schema_item_item_link_perspective's old UNIQUE(entity_id, link_definition_id) is gone.

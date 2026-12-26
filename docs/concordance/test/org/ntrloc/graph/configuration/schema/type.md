# org.ntrloc.graph.configuration.schema.type (tests)

Comments moved out of this package's code: the originals of what was cut or reworded there, and pointers into the
design documents. See [the concordance README](../../../../../../README.md).

## BinaryLinkSchemaIntegrationTest

### `BinaryLinkSchemaIntegrationTest`

References: docs/ntrloc-binary-space-plan.md §5.3

## SchemaAdminControllerIntegrationTest

### `SchemaAdminControllerIntegrationTest`

Covers SchemaAdminController's schema/controlled-list/mutation endpoints. Uses a fresh,
UUID-suffixed item type + property per test (via SchemaService directly) rather than
CoordinatorTestDomainInitializer's shared fixture, since the controlled-list tests mutate a
specific property's controlled-list state and shouldn't risk perturbing another test class's
assumptions about that fixture.

### `SchemaAdminControllerIntegrationTest#createOrReplaceControlledList_refreshesTheCachedAdminSchema()`

Regression test: createOrReplaceControlledList used to write controlled lists directly,
bypassing schemaService.applyMutations (and therefore its cache-rebuild-and-broadcast tail)
entirely. Without an explicit refresh, GET /api/admin/schema kept serving its pre-write
cached snapshot -- controlledListId still null -- indefinitely, confirmed live against a
running dev server before SchemaService.refreshCache existed. This asserts the fix by
reading back through the same cached path (schemaService.getAdminSchema()), not just the
dedicated GET .../controlled-list endpoint (which always re-queries the DB fresh and so
would never have caught this).

## SchemaServiceIntegrationTest

### `SchemaServiceIntegrationTest`

Covers SchemaService.applyMutations()'s mutation types that nothing else in the suite exercises
(jacoco showed create/delete-item, create-link-with-perspectives, create-state-machine/state/
transition already covered via other fixtures -- e.g. RegisterProjectionTestDomainInitializer --
but every trait mutation, every update*/delete* mutation, and ReplaceControlledListMutation
were not), plus buildAdminSchema()/buildSchema()'s trait-inheritance branches (a property or
perspective defined on a trait, surfaced on every item implementing it), which nothing else
exercises either since no other fixture in the suite gives an item a trait.

One shared trait-implementing-item scenario (see itemWithTraitAndCrossTraitLink()) covers the
trait-inheritance branches in both buildAdminSchema() and buildSchema() at once, including
requireKnownItemOrTrait()'s trait-target branch (a link perspective whose target is a trait, not
an item type -- see that method's own class comment on why that distinction matters) and
TargetEntityView's "trait" kind (as opposed to "item").

### `SchemaServiceIntegrationTest#createControlledListMutation_withARefId_resolvesInTheSameBatch_viaNewControlledListReference()`

CreateControlledListMutation's own refId, resolved by a NewControlledListReference later in
the *same* batch -- the whole point of adding it: create-and-attach as one real mutation
batch (what SchemaAdminController's own PUT endpoint now does) instead of the two-call,
look-it-up-by-name-in-between dance the test above still demonstrates for the "list already
has a real id" case.

### `SchemaServiceIntegrationTest#getSchema_forAUserLackingItemTypeReadOnOneType_hidesThatTypeButShowsAGrantedOne()`

--- Schema-view filtering by item-type:read permission (UserSchemaService.getProjectionSchema) ---

A user not added to the default "everyone" group (which auto-grants item-type:read on every
item type, existing or future -- see DefaultUserGroupInitializer.onItemTypeCreated) starts
with zero item-type visibility; granting read on only one of two fresh types proves the
filtering is genuinely per-type, not just "sees nothing."

## SchemaStoreIntegrationTest

### `SchemaStoreIntegrationTest`

Covers SchemaStore's update/delete methods and trait CRUD, none of which were previously
exercised -- SchemaService's own tests only ever *create* schema objects (see this class's
jacoco gap: every create*/getAllX method was already covered, every update*/delete* method
wasn't). Talks straight to the repository, not through SchemaService.applyMutations()'s
higher-level mutation API, since these are plain CRUD wrappers being tested in their own right.

## SchemaToolsIntegrationTest

### `SchemaToolsIntegrationTest`

Proves the whole MCP-tool-dispatch path for this tool, end to end -- same motivation as
ProjectionToolsIntegrationTest (see its own comment); zero tests existed for any of the four
MCP tool services before Part C/D of docs/ntrloc-principal-enforcement-plan.md. Unlike
Projection/Mutation, getSchema's response isn't filtered by the resolved principal at all (see
SchemaTools's own comment) -- what this proves is narrower and specific to that: an
unauthenticated caller is still rejected, and an authenticated one still gets the schema back,
even though the principal itself does nothing beyond existing.

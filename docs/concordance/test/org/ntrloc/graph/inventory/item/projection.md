# org.ntrloc.graph.inventory.item.projection (tests)

Comments moved out of this package's code: the originals of what was cut or reworded there, and pointers into the
design documents. See [the concordance README](../../../../../../README.md).

## BinaryContentIntegrationTest

### `BinaryContentIntegrationTest`

References: docs/ntrloc-binary-space-plan.md §10

## EntityCrossTypeProjectionIntegrationTest

### `EntityCrossTypeProjectionIntegrationTest`

Phase 2 of item-type inheritance: the cross-type query engine (RegisterStore.
projectAcrossTypes, SchemaService's supertype-inclusive/trait-implementer resolvers, and
ItemReadService's dispatch between the single-table and cross-type paths), driven end to end
through the real /api/projection/collection HTTP endpoint against a real Postgres, matching
AuthorizationEndpointsIntegrationTest's own style for the permission-scoped case.

### `EntityCrossTypeProjectionIntegrationTest#collectionProjection_silentlyDropsAnUnreadableBranch_butStillWorksForReadableOnes()`

References: docs/ntrloc-roles-plan.md A.4

## HeldShapesQueryIntegrationTest

### `HeldShapesQueryIntegrationTest`

References: docs/ntrloc-schema-evolution-plan.md step 5.5

## InstanceReadFilteringIntegrationTest

### `InstanceReadFilteringIntegrationTest`

Slice B: the item/link existence semi-joins wired into RegisterStore's actual query
paths (project/projectAcrossTypes, projectOne, and the link query in RegisterStore), driven through
ItemReadService exactly the way the real HTTP endpoints do. Every non-admin fixture user can see the
fixture types (through roles that read no items) -- so every test here is isolating the
*instance*-level category gate specifically, not type-level visibility.

### `InstanceReadFilteringIntegrationTest#grantLinkRead(UUID, UUID, NtrlocPrincipal)`

References: docs/ntrloc-marker-admin-ui-design-notes.md

### `InstanceReadFilteringIntegrationTest#singleItemProjection_typeNotGrantedAtAll_throwsNotFound()`

Covers requireReadAccess's own type-level gate (ItemReadService) on the
single-item projection path specifically -- AuthorizationEndpointsIntegrationTest already
covers this same gate on the *collection* path, and the test above covers this path's
separate *instance*-category gate, but nothing yet proved the type-level gate also fires here
(newUserInEveryoneUserGroup's own fixture user always has type-level read, by design, so it
can't exercise this). A user never added to "everyone" at all has zero item-type:read.

## ItemBinariesProjectionIntegrationTest

### `ItemBinariesProjectionIntegrationTest`

References: docs/ntrloc-binary-space-plan.md §5.3

## ItemProjectionEngineIntegrationTest

### `ItemProjectionEngineIntegrationTest`

Covers ItemProjectionEngine.project(...) and its supporting machinery (predicate
translation, faceting, sorting/pagination, link expansion, state-change projection, schema-change
table management) -- the read/query side of the class. The write side (create/update/delete via
the ledger/coordinator) is already exercised by MutationControllerIntegrationTest and
LedgerRegisterCoordinatorIntegrationTest; this file deliberately doesn't repeat that. State
changes here go straight through the coordinator (setState() helper) rather than an ItemWriteService
entry point -- StateMachineExecutionIntegrationTest covers start/executeTransition end to end.

### `ItemProjectionEngineIntegrationTest#category`

Every book this test class creates gets this value stamped onto testCategory
(RegisterProjectionTestDomainInitializer's own comment on why that property exists), and
project() below always ANDs a "testCategory = this test's category" predicate into whatever
filter the test asked for -- so a facet/sort/pagination query run by one test method can
never see another method's leftover rows, without every test having to remember to scope
itself manually. Tests that instead look up a single, specific item by id (setState,
projectOne) don't need this -- an exact id can't collide with another test's rows either way.

### `ItemProjectionEngineIntegrationTest#createBookWithDimensionsMaterial(String, String)`

Sets dimensions.material specifically -- the fixture's one nested, facetable property
(RegisterProjectionTestDomainInitializer's own comment on why it lives under "dimensions"
rather than as a new top-level property). Kept separate from the main createBook overloads
above, which are already at their practical parameter-count limit and have no other caller
that needs this field.

### `ItemProjectionEngineIntegrationTest#propertyValuePredicate_comparisonOperators_onNumericProperty()`
At `createBook("Short", 300, true, "Fiction");`

pageCount is stored as JSONB text (rt.properties->>'id'), and PropertyValuePredicate.value
is itself a plain String -- comparisons are therefore lexicographic, not numeric. Using
same-digit-length values (300/400/500) keeps lexicographic and numeric ordering in
agreement, so this test exercises the operator translation itself without also asserting
on that text-vs-numeric-comparison behavior, which is a separate concern.

### `ItemProjectionEngineIntegrationTest#requestedFacetsAsEmptyList_autoPopulatesFromEveryFacetableProperty()`
At `var spec = new CollectionProjectionSpec(BOOK_TYPE, null, null, null, null,`

Empty list (not null) means "every facetable property on this item type" --
facetableFieldsFor's own contract. title/pageCount aren't facetable (title has no
controlled list, pageCount isn't STRING/BOOLEAN), so inStock, genre, condition, format, and
the nested dimensions.material should show up here -- the last one specifically exercises
collectFacetableFieldNames' recursion into an OBJECT property, not just top-level fields.

### `ItemProjectionEngineIntegrationTest#stateMachineFacet_ordersBucketsByWorkflowPositionNotCount()`
At `String itemTypeName = "RegisterProjectionTestFacetOrderThrowaway";`

Deliberately NOT the shared AVAILABILITY_MACHINE fixture -- StateMachineExecutionIntegrationTest
adds its own ad-hoc transitions to that machine (GuardedRetire, Archive) and never cleans
them up, since schema mutations (unlike the category-scoped rows other tests in this file
create) aren't test-scoped. That's harmless for count-based assertions but would make this
test's expected order depend on suite execution order, so it gets its own throwaway item
type + machine instead, torn down at the end.

Graph: START -> Available -> OutOfStock -> Discontinued (plus an OutOfStock -> Available
cycle back). Rank-distance from START is Available=1, OutOfStock=2, Discontinued=3 --
deliberately give the *last*-ranked state the most items, so a count-based ordering (the
old behavior) would produce a different, wrong order here.

### `ItemProjectionEngineIntegrationTest#projection_forAnItemNotInAMachine_andNotStartable_omitsTheMachineEntirely()`

A machine that's neither active nor startable by the caller has nothing to report -- no
current state, no Start affordance -- so its entry is omitted entirely rather than surfacing
as startable:false with nothing else useful in it. Non-admin, zero grants of any kind:
this bypasses ItemReadService's own item:read gate (see projectOne's own comment -- that
check happens one layer up, not here), which is fine since this test only cares about the
states filtering, not item-level visibility.

### `ItemProjectionEngineIntegrationTest#projection_withoutIncludePermissionsOrIncludeStates_omitsBothByDefault()`

ProjectionSpec.includePermissions/includeStates default to false -- a plain CollectionProjectionSpec
(via its legacy constructors, which don't expose these two fields at all) must come back with
both null even for an active machine and an admin, who would otherwise always get real
values for both. Distinct from the two tests above/below: this covers the opt-in mechanism
itself, not the content of what's returned once opted in.

### `ItemProjectionEngineIntegrationTest#projection_withoutIncludePermissionsOrIncludeStates_omitsBothByDefault()`
At `var spec = new CollectionProjectionSpec(BOOK_TYPE, null, null, null);`

Scoped via the project(spec) helper (testCategory), not a raw, unfiltered
projectionEngine.project(...) call -- unscoped, this queries every
RegisterProjectionTestBook row ever created across the whole suite's shared container,
and the default page size can cut off before reaching this test's own book once enough
other tests have created rows of their own.

### `ItemProjectionEngineIntegrationTest#removingAnItemType_keepsItsRegisterTable()`

References: docs/ntrloc-schema-evolution-plan.md

### `ItemProjectionEngineIntegrationTest#malformedPropertiesJsonInTheRegisterRow_failsClearlyRatherThanSilently()`
At `jdbcClient.sql("UPDATE " + tableName + " SET properties = '[1, 2, 3]'::jsonb WHERE register_item_id = "`

Postgres's jsonb column type itself rejects syntactically invalid JSON at write time, so
there's no way to get truly malformed JSON into this column -- what parseJsonb's catch
block actually guards against is syntactically valid JSON of the wrong shape. A JSON
array passes Postgres's own validation but can't deserialize into the Map parseJsonb
expects, which is exactly what reaches the catch block in practice (a properties column
that isn't a JSON object at all).

### `ItemProjectionEngineIntegrationTest#projectOne_ignoresAnUncommittedStagedRowByDefault()`

Foundational visibility guarantee, not previously covered anywhere: every projection method
must ignore UNCOMMITTED register rows by default, with no exceptions and no method treated as
more important than another. Stages (prepares, never commits) a book directly through the
coordinator -- not createBook(), which always goes through the full HTTP mutation flow and
commits immediately -- so there's a genuinely UNCOMMITTED row to try to see past.

## ProjectedUserInfoIntegrationTest

### `ProjectedUserInfoIntegrationTest`

Proves UserInfo actually shows up where the user asked for it: createdBy/updatedBy within a
real projection response (both single-item and collection), resolved by ProjectedUserInfoEnricher
at the ItemReadService layer -- going through ItemReadService (not RegisterStore
directly, unlike RegisterProvenanceIntegrationTest) is the whole point here, since enrichment
only runs at that layer precisely because RegisterStore must never import the
security partition.

## ProjectionToolsIntegrationTest

### `ProjectionToolsIntegrationTest`

Proves the whole MCP-tool-dispatch path for this read tool, end to end -- something no test
exercised at all before Part C of docs/ntrloc-principal-enforcement-plan.md (zero tests existed
for any of the four MCP tool services). Called as a real autowired Spring bean (so its own AOP
proxy, and every proxy of every bean it calls through -- ItemReadService, AccessService --
is genuinely in play, not bypassed via direct instantiation), with a mocked
McpSyncRequestContext standing in for the one piece that would otherwise need real MCP wire
protocol machinery to construct; everything downstream of transportContext() is the real,
production call chain.

### `ProjectionToolsIntegrationTest#projectItems_withAValidBearerToken_succeeds()`

The property that matters here: a real, authenticated MCP call makes it all the way through
ItemReadService.project's own @PreAuthorize guard (added in Part C) without being incorrectly
rejected -- proving the new guard doesn't break the one legitimate path into this tool,
not just that an anonymous one gets refused (already covered by the test above and by this
method's own pre-existing null-check, neither of which touch ItemReadService at all).

## PropertyAndCapabilityFilteringIntegrationTest

### `PropertyAndCapabilityFilteringIntegrationTest`

Slice C: mode-2 (field/capability-affecting) permission resolution -- property:read/write and
link_property:read/write filtering, plus item:delete/link:delete capability flags. Access comes only
from roles (docs/ntrloc-roles-plan.md A.4): each test gives its fixture user a viewer or editor role
over a category put on the item under test, so it isolates the property/capability gate specifically
-- the mode-1 existence gate is covered by InstanceReadFilteringIntegrationTest.

Link grants are anchored to the *source* item's own category (categories only ever apply to items,
never links), so every link-related test below includes the link list in a role on the product.

### `PropertyAndCapabilityFilteringIntegrationTest#propertyAnEditorWrites_isReadable_becauseEditingImpliesReading()`

References: docs/ntrloc-conformance-discussion-notes.md §39

### `PropertyAndCapabilityFilteringIntegrationTest#listed(UUID, NtrlocPrincipal, Map)`

References: docs/ntrloc-schema-evolution-plan.md step 5.7

### `PropertyAndCapabilityFilteringIntegrationTest#nestedItemPropertyWithNoReadGrant_isAbsentFromTheLinkedItemsProjection()`

--- Nested item property read filtering (through a link) ---

filterPropertiesByReadGrant is shared between the top-level item and every linked item at
any depth -- these isolate the *linked* item's own property grant,
with item:read/link:read/link_property:read on the path to it otherwise fully granted, so
the only thing varying is whether "name" (the contributor's own property) is readable.

### `PropertyAndCapabilityFilteringIntegrationTest#collectionProjection_sortingOnAPropertyNotReadableByAnyCategory_throwsIllegalArgumentException()`

--- Filter/sort property-read enforcement (requirePropertyReadableByAnyCategory) ---

Distinct from the per-item property:read filtering above -- a collection query has no single
item in play yet, so this asks the coarser "could this principal ever read this property via
*any* category they hold at all," independent of which item. Where a test gives its user no other
role, it makes the type visible (typeVisibleTo) and includes no property, so it isolates this check.

### `PropertyAndCapabilityFilteringIntegrationTest#collectionProjection_sortingOnAPropertyNotReadableByAnyCategory_throwsIllegalArgumentException()`
At `UUID productId = createProduct("Widget", "red");`

The sort clause is only ever built once at least one row survives the item:read filter
(project() short-circuits on facetedCount == 0 before reaching it) -- so there has to be
a visible product here, with item:read granted but deliberately no property grant on
"color" at all, to actually exercise the sort-field check rather than trivially returning
empty before it runs.

### `PropertyAndCapabilityFilteringIntegrationTest#itemProjection_explicitlyRequestedLinkPerspectiveWithoutLinkReadGrant_returnsNoLinks()`

--- Explicitly requested links ---

As for properties: naming a perspective is allowed whether or not the caller may read it; each
item returns its links through it only if one of that item's categories grants link read on it. An
error would reveal that links exist.

### `PropertyAndCapabilityFilteringIntegrationTest#createFacetableItemType()`

--- Facet property-read enforcement (resolveRequestedFacets/buildTermsFacetFilterFragment) ---

Facets resolve property names through the same path filter/sort already use, so the same
"any category" check applies -- a fresh item type with its own facetable BOOLEAN property
(facetable without needing a controlled list, see AdminPropertyDefinitionView.usableAsFacet's own comment), never
touching the shared fixture's own (non-facetable) properties.

## RegisterProjectionTestDomainInitializer

### `RegisterProjectionTestDomainInitializer#initSchema(SchemaService)`
At `property("condition", PropertyType.STRING, PropertyCardinality.SINGLE, true),`

condition/format both back onto a controlled list, but deliberately differ from
genre/dimensions.material in whether that list's values carry a label distinct
from the value (condition) or no label at all (format) -- see rule (4) of the
controlled-list design: projection/facet label resolution only has real
behavior to exercise when label != value, and bare-scalar passthrough only has
real behavior to exercise when a list has no labels whatsoever. genre/material
happen to set label == value, which looks identical to "no label" in every
assertion that only checks FacetBucket.value() or a bare property value, so
neither of those actually covers either case on its own.

### `RegisterProjectionTestDomainInitializer#initSchema(SchemaService)`
At `property("testCategory", PropertyType.STRING, PropertyCardinality.SINGLE)),`

Not a domain property -- exists purely so the test class can scope every
query down to one test method's own rows despite every test sharing the
same singleton Postgres container and register table (AbstractIntegrationTest's
own class comment on why it's a singleton, not per-class). No controlled
list, so it's also not facetable -- doesn't show up in the "every
facetable property" auto-populate test.

### `RegisterProjectionTestDomainInitializer#initSchema(SchemaService)`
At `List.of(`

Two property groups, deliberately sharing a leaf name ("widthCm"), so dot-path
resolution/filtering tests can exercise a real group-scoped lookup
(dimensions.widthCm vs packaging.widthCm), not just a single unambiguous nested
property. "dimensions.material" is facetable so facet tests can exercise
ItemProjectionEngine.collectFacetableFieldNames' recursion through groups --
a facetable leaf one level deep, resolved/auto-discovered under its dot-path
name, the same way a top-level facetable property is.

### `RegisterProjectionTestDomainInitializer#initSchema(SchemaService)`
At `var genreList = controlledListStore.createList("RegisterProjectionTestGenre", PropertyType.STRING);`

genre is controlled-list-backed AND marked facetable=true, so it exercises the STRING
branch of usableAsFacet (which requires both); inStock is BOOLEAN and also marked
facetable=true, exercising the BOOLEAN branch (no controlled list needed, but the
explicit admin opt-in still is) -- between the two, both facetable-property code paths
are covered, not just one.

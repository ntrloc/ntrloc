# org.ntrloc.graph.configuration.schema.type

Comments moved out of this package's code: the originals of what was cut or reworded there, and pointers into the
design documents. See [the concordance README](../../../../../README.md).

## BinaryLinkMutationApplier

### `BinaryLinkMutationApplier`

References: docs/ntrloc-binary-space-plan.md §5.3

## ItemMutationApplier

### `ItemMutationApplier#apply(DefinitionMutation, Map)`

A flat dispatch by design -- each branch used to carry its own nested loop/conditional logic
inline, which pushed this method's own Cognitive Complexity to 17 (Sonar's S3776, limit 15):
every nested control-flow structure inside an instanceof branch was penalized twice, once
for its own nesting and once for sitting inside the branch's own nesting level. Delegating to
a private method per mutation type removes that outer nesting layer -- each handler's own
complexity is far lower in isolation (worst case 4), and this method is now just a sequence
of flat, unnested checks.
refIdToEntityId: a created item type's (or trait's) id, by its refId, for later mutations in the batch.

## LinkMutationApplier

### `LinkMutationApplier#apply(DefinitionMutation, Map)`

Flat dispatch by design -- see ItemMutationApplier.apply()'s own comment for why: each
instanceof branch used to carry its nested loop/conditional logic inline, which is what
pushed this method's Cognitive Complexity to 19 (Sonar's S3776, limit 15). Delegating to a
private method per mutation type drops the outer nesting layer everything inside a branch
used to inherit.
refIdToEntityId: item types and traits created earlier in the batch, by refId, for a perspective's itemRefId.

## PropertyReferenceCheck

### `PropertyReferenceCheck`

References: docs/ntrloc-schema-evolution-plan.md

## SchemaAdminController

### `SchemaAdminController#createOrReplaceControlledList(UUID, CreateControlledListRequest)`

Goes through schemaService.applyMutations like every other schema write now -- no more
reaching around it straight to ControlledListService (see CreateControlledListMutation's own
refId and SchemaService.applyMutations' own comment on why that bypass existed and what
closed the gap). The "does this property already have a list" branch stays here, since it's
this endpoint's own create-or-replace ergonomics, not a concern either mutation type owns --
it just now ends in a real mutation batch either way instead of a direct manager call.

## SchemaController

### `SchemaController`

References: docs/ntrloc-schema-evolution-plan.md step 5.4

## SchemaElementStatusStore

### `SchemaElementStatusStore`

References: docs/ntrloc-schema-evolution-plan.md

## SchemaElements

### `SchemaElements`

References: docs/ntrloc-schema-evolution-plan.md step 1.1

## SchemaMutationValidation

### `SchemaMutationValidation#requireUniqueName(Set, String, String)`

--- Names ---

A property or group's name only needs to be unique among its siblings -- the other properties
and groups directly under the same parent. Properties and groups live in separate tables, so
that can't be a DB constraint; it is enforced here, in the application.

An item type's top level is the exception to "just look at the parent". Its own properties and
groups, those of every trait it implements, and those of its whole supertype chain (in both
directions -- a subtype inherits whatever is added to a supertype) share one flat namespace: a
trait's members appear on the item type under their own names, so how a type is composed never
shows in a path. Its link perspectives form a second namespace of the same shape -- a
perspective name appears once per item type. Inside a link type or a group there is nothing
else in the namespace, so the sibling check is all it takes; a trait's top level is checked
against every item type that implements it.

### `SchemaMutationValidation#requirePerspectiveNameAvailable(SchemaStore, UUID, String, UUID)`

A perspective named `name`, one end of link linkId, on an item type or trait. On an item type
it joins that type's perspective namespace; on a trait, the trait's own and every implementing
item type's.
owner: the perspective being renamed, or (for one not created yet) anything no existing perspective
is, such as its new link's id.

### `SchemaMutationValidation#requireKnownItemOrTrait(SchemaStore, UUID)`

Despite the parameter name (CreatePerspectiveDefinitionMutation.itemId(), inherited here),
a perspective can target either an item type or a trait -- schema_item.id and
schema_trait.id are both valid values for schema_item_item_link_perspective.entity_id (see
that column's own comment in V1_0_0_1__baseline.sql -- it's deliberately polymorphic and has no
FK constraint of its own, so this is the only place a bad id gets caught at all). Checking
only getAllItems() meant any perspective whose target was actually a trait (e.g. Pack ->
PackComponent, where PackComponent is a trait implemented by several item types, not an
item type itself) threw "Unknown item" here even though the id was perfectly valid -- just
valid for a trait.

### `SchemaMutationValidation#requireTraitNotInUse(SchemaStore, UUID)`

Deletion must never be allowed to touch already-persisted instance data, even behind a
confirmation -- ntrloc's data is append-only/immutable by design. "Not in use" is therefore
a hard, symmetric gate for both traits and item types, not a warn-and-proceed check: if
either is in use, the fix is for the admin to remove the in-use references first (unassign
the trait, delete the items), never for the deletion itself to cascade into that data.

### `SchemaMutationValidation#requireItemTypeNameAvailable(SchemaStore, String, UUID)`

A supertype must be a concrete item type -- unlike a link perspective's polymorphic
target (see requireKnownItemOrTrait), "is-a" identity doesn't make sense against a trait,
which is a horizontal capability with no identity claim of its own.
An item type's name is its own among item types, and a trait's among traits (the database's unique
indexes say the same; this says it in words). `self` is the one being renamed, or null for a new one.

### `SchemaMutationValidation#facetableType(PropertyType)`

Facetable is an admin-controlled opt-in (AdminPropertyDefinitionView.usableAsFacet), but
only ever meaningful on top of real structural eligibility -- SINGLE cardinality, and
either BOOLEAN or a type that can carry a controlled list (ControlledListValues.SUPPORTED_TYPES).
Deliberately does NOT also require a controlled list already be
attached: an admin drafting a brand-new property has no property id yet to attach one to
(that's a separate call, after this one returns), so "facetable checked, list not attached
yet" is a normal, transient step in the real workflow, not an invalid state -- it just means
usableAsFacet won't actually treat it as facetable until the list catches up. What this
rejects is only the combinations that could never be valid regardless of sequencing:
LIST/SET cardinality, or a type that can't carry a controlled list and isn't BOOLEAN.

## SchemaService

### `SchemaService#SCHEMA_CHANGED_TOPIC`

Cluster-wide "the schema changed, refresh your own copy" signal -- an ITopic, not the
IMap.put()-as-a-side-channel trick the old domain-graph-starter SchemaManagerImpl used
(its own comment flagged that as a hack). Every node's own SchemaService, including the one
that made the change, subscribes; the publishing node's rebuild already happened locally
(see applyMutations), so its own message is filtered out by publishing-member comparison
rather than skipped some other way.

### `SchemaService#cachedAdminSchema`

AtomicReference, not a plain volatile field: rebuildCache() can now run on the Hazelcast
message-listener thread (a remote node's change arriving) as well as on whatever thread
called applyMutations() -- readers of getAdminSchema() need to see a completed
rebuild from either thread promptly, not just eventually. AdminSchemaView is
itself an immutable record, so this is safe publication of the reference either way.

### `SchemaService#applyMutations(List)`

Returns one ControlledListMutationResult per controlled list the batch created: the caller's
only way to learn a new list's id. Later mutations in the batch refer to a list, item type or
trait created earlier in it by its refId.

The batch is all-or-nothing: one transaction covers every mutation, including the register
tables, grants and pipelines the SchemaChangeEvent listeners create along the way, and a
SchemaApplyingEvent listener (roles, pipelines, guards or display labels that would no longer be valid) may
still refuse it. What it changed goes into the live changelog in the same transaction (SchemaHistory), item
types' and traits' structural revisions keep up with it (StructuralRevisions), and so do open transitions
(Transitions). The cache is
rebuilt (and other nodes told) only after that transaction commits.

### `SchemaService#resolveSupertypeInclusiveItemTypeIds(UUID)`

Root plus every transitive descendant -- the "polymorphic by default" resolution a
supertype-rooted cross-type query needs. Cycles can't exist (SchemaMutationValidation.
requireNoSupertypeCycle guards every supertype assignment), but result.add()'s
already-present check is a cheap defensive guard against ever infinite-looping if that
guard were somehow bypassed, rather than trusting it silently.

### `SchemaService#resolveTraitImplementerItemTypeIds(UUID)`

Every item type that implements the given trait, directly or via any ancestor in its
supertype chain. AdminItemDefinitionView.traits() only reflects an item's own direct
assignments (it isn't walked up the chain the way properties/links/state machines are), so
a naive itemTraits.contains(traitId) check would miss a subtype whose supertype implements
the trait -- this walks the chain explicitly instead.

## SchemaStore

### `SchemaStore#removeItem(UUID, UUID)`

References: docs/ntrloc-schema-evolution-plan.md

### `SchemaStore#bindParent(StatementSpec, PropertyOwnerRef)`

--- Properties and property groups ---

Every property and every group has exactly one parent, held in parent_* columns with a CHECK
that exactly one is non-null -- so a row is always created *with* its parent, and a move is a
single UPDATE that swaps which column is set. There is no separate associate/dissociate step.

### `SchemaStore#getAllBinaryLinkIds()`

References: docs/ntrloc-binary-space-plan.md §5.3

### `SchemaStore#mark(String, UUID, UUID)`

References: docs/ntrloc-schema-evolution-plan.md

## SchemaTools

### `SchemaTools#getSchema(McpSyncRequestContext)`
At `principalResolver.requirePrincipal(requestContext);`

Still rejects an unresolvable caller (Part D) even though the admin schema isn't
filtered by identity -- unlike SchemaService.getSchema(principal), which
scopes its result to a non-admin caller's grants, getAdminSchema() here
is deliberately still the full, unfiltered view every MCP caller gets (explicitly
confirmed in scope by the user, see docs/ntrloc-principal-enforcement-plan.md, Part D):
an MCP agent needs to see the whole schema to construct valid projection/mutation
requests against item types it may not itself be able to read or write. Requiring a
real principal here is a floor against anonymous MCP access, not content filtering.

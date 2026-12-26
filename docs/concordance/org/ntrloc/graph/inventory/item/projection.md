# org.ntrloc.graph.inventory.item.projection

Comments moved out of this package's code: the originals of what was cut or reworded there, and pointers into the
design documents. See [the concordance README](../../../../../README.md).

## BinaryContentPaths

### `BinaryContentPaths`

References: docs/ntrloc-binary-space-plan.md §10

## DisplayBinaries

### `DisplayBinaries#heldHere(ProjectedItem)`

References: materialized-proxies-design §9.10

## ItemBinaries

### `ItemBinaries`

References: docs/ntrloc-binary-space-plan.md §5.3

## ItemBinaryContentController

### `ItemBinaryContentController`

References: docs/ntrloc-binary-space-plan.md §10

## ItemEditReader

### `ItemEditReader`

References: docs/ntrloc-schema-evolution-plan.md

## ItemLinkCountEdit

### `ItemLinkCountEdit`

References: docs/ntrloc-schema-evolution-plan.md

## ItemProjectionEngine

### `ItemProjectionEngine`

References: docs/ntrloc-architecture-rationalization.md §5.1

### `ItemProjectionEngine#SAFE_FIELD_NAME`

Each dot-separated segment (one per level of property-group nesting) follows the same
identifier shape as a bare field name did before dot-paths existed. Quantifiers are
possessive (++/*+) so the engine never backtracks into them -- each segment's own \w*+ can't
be re-split against the outer repetition, which is what a client-controlled field name would
need to trigger catastrophic backtracking on a pathological input.

### `ItemProjectionEngine.DisplayLabelPatternsCache`

Memoizes resolveEffectiveDisplayLabelPatterns() by reference-identity of the last-seen
AdminSchemaView -- schemaService.getAdminSchema() only ever returns a new instance when
rebuildCache() runs (on any schema mutation), so a normal run of project()/projectOne()/
projectAcrossTypes() (which each call assembleProjectedItems, and thus this resolution,
once) is a cache hit rather than an O(item types) supertype-chain walk every time.
schema and resolved are updated together as a pair, so they're held in one AtomicReference
rather than two volatile fields -- otherwise a racing reader could see the new schema but
the stale resolved map (or vice versa).

### `ItemProjectionEngine#collectFacetableFieldNames(List, List, String)`

Recurses through property groups so a nested facetable property (e.g. "dimensions.unit", or a
trait's "File.mimeType") is auto-discovered by facets: [] the same as a top-level one, using
the same dot-path naming resolvePropertyId understands for explicit facet requests. Groups are
structural and never facetable themselves. No cardinality guard needed on the recursion: a
group holds each of its properties at most once per item, so a child's value is never
multi-valued through nesting (LIST/SET cardinality is ruled out by isTermsFacetable).

### `ItemProjectionEngine#resolveRequestedFacets(CollectionProjectionSpec, UUID, UserGrantsView)`

spec.facets() empty (not null) means "every facetable property" -- auto-populated, same
"give me everything you can" semantics as an empty/null explicit properties list elsewhere,
so an unreadable one is silently excluded here rather than rejected. A non-empty list is an
explicit request naming specific fields, which has to be a loud rejection instead if any of
them is unreadable -- same rule filter/sort already apply, via the same check.

### `ItemProjectionEngine#isTermsFacetable(AdminPropertyDefinitionView)`

Facetable is an explicit admin declaration (schema_property.facetable), not inferred purely
from shape -- see SchemaMutationValidation.requireFacetableEligible's own comment on why.
The structural check stays here too, not just at mutation time: it's what keeps an admin's
"facetable" flag from ever being treated as usable before a controlled-list-backed
property's list is actually attached (a real, normal sequencing gap in the admin workflow --
attaching a list requires the property to already have an id), rather than rejecting that
sequencing outright the way mutation-time validation does for combinations that could never
be valid. Not restricted to STRING -- any type a controlled list can back (see the admin
UI's own CONTROLLED_LIST_TYPES) is eligible once one is actually attached; BOOLEAN is the
one type that's facetable without a controlled list at all, since true/false is already a
closed set.

### `ItemProjectionEngine#projectAcrossTypes(Set, CollectionProjectionSpec)`

Parallel to project(), not a refactor of it: the single-table path is proven and
read-performance-critical, and reshaping it to always route through an N-branch code path
risked destabilizing it for the (still overwhelmingly common) case of a type with no
descendants. ItemReadService only calls this once a resolved type set actually has more
than one member.

### `ItemProjectionEngine#projectAcrossTypes(Set, CollectionProjectionSpec, UserGrantsView, CategorySource)`
At `UUID representativeItemTypeId = branches.getFirst();`

Property/sort/facet field names resolve against a single representative branch, not each
one individually -- deliberate: every branch in a resolved set is guaranteed (by
construction of SchemaService's resolvers) to have inherited whichever properties are
common to the whole set, so any single member resolves them identically. A field valid on
only one specific sibling branch correctly fails to resolve here, same as it would
against project() for that branch alone -- querying it means querying that concrete type
directly, not polymorphically. Known minor wrinkle: Set has no defined order, so an empty
spec.facets() ("auto-populate every facetable property") auto-populates from whichever
branch happens to land here, not necessarily the query's literal root -- for a supertype
query that can pull in a sibling's own facetable property alongside the shared ones. Not
incorrect (branches lacking that property just contribute no values to it), just
possibly slightly more inclusive than strictly necessary in that one case.

### `ItemProjectionEngine#projectOne(UUID, UUID, Map, UserGrantsView)`

Kept at "always include everything" -- unlike ProjectionSpec's HTTP-facing "default false"
policy (see its own comment), this overload has no spec to consult and predates
includePermissions/includeStates entirely; it's what every direct-Java caller (mostly tests)
already relied on. ItemReadService.project, the real HTTP-facing caller, goes through
the RenderOptions overload below instead, with real flags read off the caller's own spec.

### `ItemProjectionEngine#projectOne(UUID, UUID, RenderOptions)`

permissions here only filters this item's *links* (see toLinkAccess) -- the item's own
existence isn't gated by this method at all, deliberately: unlike a paginated collection,
there's no totalCount/pagination correctness that requires it to be baked into this query,
so the caller (ItemReadService) checks UserGrantsView.mayReadItem before ever calling
this, exactly like it already does for the type-level requireReadAccess check -- cheaper,
since a denied request never pays for fetching the item's own (possibly large) properties.

### `ItemProjectionEngine#isPropertyReadableByAnyCategory(UserGrantsView, UUID)`

Unlike filterPropertiesByReadGrant (gated by a specific item's own categories), filter/sort
resolution has no single item in play -- a query spans every instance of a type. So this asks
the coarser question "could this principal ever read this property, via *any* category they
hold at all" rather than "can they read it on this one item." Rejecting a filter/sort target
this way can't leak which instances exist or what's on them (the response is still reduced to
whatever the real per-item checks allow); it only ever rejects a query shape the principal has
no conceivable use for, same spirit as resolvePropertyPath's own "unknown property" rejection
just above -- both are IllegalArgumentException, both map to 400 the same way.

### `ItemProjectionEngine#filterPropertiesByReadGrant(Map, Set, Map)`

Filters a still-property-ID-keyed JSONB map down to what's readable, before namesForIds
resolves it -- redaction has to happen at the ID level, namesForIds has no concept of
permission. propertyReadGrantsByCategory == null means "don't filter at all" (admin).
Applies the same whether or not the caller named the property: an item whose categories don't
grant it simply comes back without it, so a response never reveals what a caller can't see.

### `ItemProjectionEngine#buildPermissions(UserGrantsView, Set, Map, Set, PropertyRoot, Map)`

edit is a nested tree mirroring the item type's own property structure -- see
ProjectedItemPermissions' own comment for the exact shape and why. delete is a plain
capability flag. Admin goes through the same buildEditTree walk as everyone else
(buildFullEditTree just never has to check a granted-id set to know the answer is "yes") --
no shortcut, so edit's shape never depends on who's asking.

### `ItemProjectionEngine#creatableLinkPerspectiveNames(Set, Map, Map)`

Advisory only, like ProjectedItemState.startable -- names the perspectives this item's category
set grants link:create on, without regard to whether any *specific* target would actually be
creatable through them (target readability can only be checked once a real target id is on the
table, at actual mutation time -- see ProjectedItemPermissions' own comment). A perspective
name appears once even if multiple AdminItemLinkPerspectiveView entries share it.

### `ItemProjectionEngine#buildEditTree(List, List, Set)`

Bottom-up: a node whose own scalar children are ALL granted collapses its "scalars" entry to
["*"] rather than naming each one; a group with nothing writable anywhere beneath it is
omitted from "groups" entirely, same as a fully-uncovered node returns null and is omitted by
its own parent. Every node keeps the same {scalars, groups} shape regardless of how much of it
is granted. Advisory only: dynamic properties never appear here, and a group is only ever
structure -- it is listed because something inside it is writable, never as a grant of its own.

### `ItemProjectionEngine#buildFullEditTree(List, List)`

Admin's counterpart to buildEditTree -- every scalar is granted by definition, so this
never needs a granted-id set, but keeps the identical {scalars, groups} shape (always "*",
never a per-name list) so a client can't tell which principal it's looking at from edit's
shape alone. Only returns null for a node with nothing at all, which real schema content
never produces.

### `ItemProjectionEngine#buildLinkPermissions(UserGrantsView, Set, UUID, PropertyRoot)`

A link's own permissions differ from buildPermissions' shape in exactly one way: delete is
perspective-keyed (category_grant_item_item_link_perspective.can_delete), not a flat category set, since
link:delete is anchored to the source item's category via the specific perspective traversed --
same reasoning as link:read's own filtering above. Edit (link_property:write) uses the same
tree shape as buildPermissions, since link properties can sit inside groups too.

### `ItemProjectionEngine#keysToStrings(Map)`

The register's JSONB property columns are keyed by property id (stringified), never by name
-- ids are stable, names are mutable (renameable via UpdatePropertyDefinitionMutation), and a
register row has to keep meaning the same thing across a rename with zero data migration.
This is the write-side half of that: LedgerEntry already carries properties keyed by id, so
there's nothing to resolve here, just a key-type change for JSON (object keys must be
strings). The read side (propertyPathsByIdForItemType/ForLinkType, used via namesForIds) is
the mirror image, resolving back to names only at the point a client-facing response is
assembled -- see assembleProjectedItems and fetchPropertiesByRegisterItemId.

### `ItemProjectionEngine#propertyPathsByIdForItemType(UUID)`

Returns each leaf property's full name path from root to leaf, not just its own name --
storage is flat (a leaf's own id), but two leaves nested under different object properties
can share a name (e.g. dimensions.length vs packagingDimensions.length), so only the full
path is unambiguous. A group's own id never appears here: nothing is ever stored
under a group's id, only under each of its leaf properties'. A trait's contributions sit
under a path segment named for the trait.

### `ItemProjectionEngine#restrictToRequestedProperties(Map, List)`

Restricts a full property-path map down to just the caller-requested subset (dot-notation
paths matching the same names ItemDefinitionView.projectableFields already exposes, e.g.
"File.name") -- null means unfiltered (today's behavior); non-null, even empty, keeps only
matches. Applied once, up front, rather than inside assembleProjectedItem: namesForIds
already silently skips any propertyId absent from the map handed to it, so trimming the map
here is sufficient to restrict the final response with no other change to assembly. Only ever
applied to a top-level item's own property map -- never to a linked item's (see
ProjectionSpec.properties()'s own comment on why that's out of scope for now).

A match is either exact, or the requested string names a *prefix* of the leaf's path (e.g.
requesting "dimensions" keeps a leaf whose path is "dimensions.widthCm") -- unambiguous the
same way a bare group name already is elsewhere: a group is never itself a leaf, so there's no
competing "return this as a scalar value" reading to collide with.

### `ItemProjectionEngine#resolvePropertyId(UUID, String)`

The inverse lookup -- a client-supplied property *name* (in a filter, sort field, or facet
field) has to resolve to the id the register actually stores before it can be used in SQL.
This also gives predicate/sort/facet validation for free: an unknown name now fails clearly
here instead of silently generating a condition that matches nothing.

propertyName may be a dot-separated path (e.g. "dimensions.length") reaching into one or more
property groups -- mirrors the write-side walk in
MutationRequestProcessor.resolveGroupValue, which resolves each segment against the
*containing* object property's own children rather than a global name index. That scoping is
required, not just mirrored for consistency: propertyPaths' own comment notes two leaves
nested under different groups can share a name (dimensions.length vs
packagingDimensions.length), so only the full path is unambiguous.

### `ItemProjectionEngine#namesForIds(Map, Map)`

Converts an id-keyed properties map (as read straight from the register's JSONB, always
flat -- storage never nests) into the nested name-keyed map a client actually wants to see,
by walking each stored leaf's full path and inserting it at the right depth, creating
intermediate maps as needed. A key that no longer resolves (the property was deleted from
the schema after this row was written) is silently dropped, same as before. The unchecked
cast is safe: only a group's name ever occupies a non-final path segment, and a
group's own id is never a storage key (see propertyPaths), so a segment can't be both an
intermediate map and a leaf value at once.

### `ItemProjectionEngine#resolveControlledListLabels(Map, Map)`

Projection rule (4): resolved once per request against whatever properties the caller is
actually about to receive (ownPropertyNames, already restricted by restrictToRequestedProperties
where applicable) rather than per row -- a controlled-list label lookup is a real query, and a
page of results shares the same schema, so paying for it once per property id here (not once
per property id per row) is what keeps this from becoming an N+1. Only properties that are both
controlled-list-backed AND whose list actually has labels (ControlledListService.getLabels
returns non-empty) end up with an entry -- an absent entry means applyControlledListLabels
leaves that property's value exactly as namesForIds already produced it.

### `ItemProjectionEngine#applyControlledListLabels(Map, Map, Map)`

Walks only the (typically tiny, or empty) set of properties resolveControlledListLabels found
to actually need wrapping, overwriting each leaf namesForIds already placed -- never creates a
new intermediate map (getAtPath returning non-null already proves the path exists), and skips a
property whose value is absent from this particular item (getAtPath returns null) rather than
writing one in.

### `ItemProjectionEngine#resolveEffectiveDisplayLabelPatterns()`

Every item type's EFFECTIVE display-label pattern (own, or inherited from the nearest
supertype that defines one), keyed by type name (schema_item.name is NOT NULL UNIQUE, so
this is unambiguous). Resolved for the whole schema, not just the branch(es) a given call is
querying: a linked item reachable via linksByItem below can be of a type completely
unrelated to the outer query, so a branch-scoped resolution (like the property-name merge
projectAcrossTypes already does) wouldn't cover it. Mirrors SchemaService's own
implementsTraitInChain walk-up-supertype-chain idiom.

### `ItemProjectionEngine#computeDisplayLabel(UUID, Map, String)`

pattern is the EFFECTIVE (already supertype-resolved) pattern for this item's type, or null
if none exists anywhere in its chain. A broken pattern (bad SpEL syntax, a property that
isn't actually a Map key so evaluation throws for some other reason) must never break
projection -- caught broadly and logged, not propagated. Evaluated with
SimpleEvaluationContext (not the default StandardEvaluationContext): no method calls, no
`new`, no type/bean references -- MapAccessor is registered so a pattern can reference
property names directly (`lastName`) rather than needing `['lastName']` map-index syntax.

### `ItemProjectionEngine.RenderOptions`

ownPropertyNames/stateMachines are pre-resolved by the caller rather than looked up here from
a single itemTypeId -- the single-table project()/projectOne() resolve them from their one
known type; projectAcrossTypes resolves a merged view across every branch instead (property
ids are globally unique across the whole schema, so a plain union of each branch's own
lookup is a safe, unambiguous merge -- an over-inclusive stateMachines list is likewise safe,
since buildProjectedItemStates already skips any machine a given row's states don't mention).
RenderOptions: what the caller asked to see, shared by project(), projectAcrossTypes() and
projectOne().
categories: where items' categories are read from, and named.
linkStandings: read where the item's own links stand against their link types' revisions, for a single-item
projection (docs/ntrloc-schema-evolution-plan.md step 4.6); a link behind carries it in ProjectedLink.behind.

### `ItemProjectionEngine#assembleProjectedItems(List, Map, Map, List, RenderOptions)`

References: docs/ntrloc-roles-plan.md A.3

### `ItemProjectionEngine#buildProjectedItemStates(Map, List, Set, UserGrantsView)`

One ProjectedItemState per state machine that's either active on this item, or inactive but
startable by this principal -- a machine that's neither (inactive, and this principal holds
no state-machine:start grant for it) has nothing to tell the caller: no current state to
report, no Start affordance to offer, so its entry is omitted entirely, same "absence means
nothing" convention buildEditTree uses. Returns null (not an empty map) when nothing survives
that filter -- either the type has no machines at all, or every machine on it does.

### `ItemProjectionEngine#toAccess(UserGrantsView, List, CategorySource)`

References: docs/ntrloc-acl-design-notes.md

## ItemReadService

### `ItemReadService`

Entity Read (docs/ntrloc-architecture-rationalization.md §5): projections, always as someone, so always
permission-filtered. Resolves the queried type (polymorphically) and the caller's access, then has
ItemProjectionEngine project. Never depends on the write side.

@ProcessAccessible: the one bean process scripts can reach, as ${itemReadService} -- for now; process
collaborators get their own typed, per-process-type facades later (§6.5).

### `ItemReadService#project(ItemProjectionSpec, String, NtrlocPrincipal)`

Polymorphic by default: itemTypeName resolves to itself plus every descendant (see
SchemaService.resolveSupertypeInclusiveItemTypeIds), so a lookup by a supertype name still
finds an item that actually exists as a concrete subtype. The permission check runs against
the item's *actual* type, not the queried name -- what matters is whether this principal can
read the concrete data being returned, not the root of however it was searched for.

### `ItemReadService#project(ItemProjectionSpec, String, UserGrantsView, CategorySource)`

References: §11.12

### `ItemReadService#project(CollectionProjectionSpec, String, UserGrantsView, CategorySource)`
At `Set<UUID> readableItemTypeIds = itemTypeIds.stream()`

A *partial* drop (some branches unreadable, at least one isn't) proceeds silently --
a principal who can't read one specific subtype should still see every other branch of a
polymorphic query, not have the whole query fail. But if filtering leaves nothing
readable at all, that has to behave exactly like the pre-existing single-type case
already tested and relied on (AuthorizationEndpointsIntegrationTest): 404, not an empty
200 -- an empty-but-200 response would leak "something exists here, you're just not
allowed to see it," which is exactly what the existing 404-not-403 principle exists to
avoid. requireReadAccess below reuses that exact same signal for the "nothing readable"
case, single-type or not.

### `ItemReadService#project(CollectionProjectionSpec, String, UserGrantsView, CategorySource)`
At `boolean displayBinary = Boolean.TRUE.equals(spec.includeDisplayBinary());`

The common case (a type with no descendants, queried by name) goes through the existing,
proven single-table path unchanged -- projectAcrossTypes only engages once polymorphism
is actually in play, not on every request.
A type lent to this domain as a referenced or placeholder type has its values at its source, so it's searched
there (peering, §11.12). A search spanning such a type and others can't be answered yet. A materialized type's
copies are held here, so it's searched here, as a local type is.

### `ItemReadService#linkedItems(LinkedItemsSpec, NtrlocPrincipal)`

References: docs/ntrloc-binary-space-plan.md §5.3

### `ItemReadService#binaryContent(UUID, UUID, UUID, NtrlocPrincipal)`

References: docs/ntrloc-binary-space-plan.md §10

## ProjectedUserInfoEnricher

### `ProjectedUserInfoEnricher`

Lives at the top level, same reason LedgerPropertyHistoryService does: it crosses partition
boundaries (register + security) that RegisterStore's own rule -- never import the
security partition, directly or via an injected resolver -- was never meant to extend to.
RegisterStore populates every ProjectedItem/ProjectedLink's createdByUserId/
updatedByUserId (plain UUIDs) but leaves createdBy/updatedBy null; this is the one place that
resolves them into real UserInfo, batched once per call across the whole tree (every item,
every link, every linked item, however deeply nested), never one lookup per node. Called from
ItemReadService right before a projection result reaches its caller -- the only three places
that construct a ProjectedItem/ProjectionResult the outside world ever sees.

## ProxyProjection

### `ProxyProjection`

Resolving proxies on demand (domain peering design summary §7): after a projection is assembled, every proxy in it
-- at the top or reached through links, however deep -- is marked as one, and its data looked up at its source
through the installed ProxyResolver, one call per source (and set of links to follow) per projection, never one per
item. What the source says replaces the proxy's (empty) values and its display label; a source that can't answer
leaves its proxies as they are, marked UNAVAILABLE, rather than failing the read: a projection resolves as far as
it can.

Lent links (§11.12): a link the projection asks for on a proxy, leading to a lent type, is of a lent link type, whose
links are never held here -- they're the source's. Such links are sent along with the lookup and what comes back is
spliced in, put in local terms: an item of a placeholder type this domain holds a proxy for comes back as that proxy
(so its own links here still work), anything else marked REACHED (its id is the source's). One hop: links asked for
beyond what comes back aren't followed.

Copies (§11.12, a materialized type's items) are held here with their values: they're read as they are, marked HELD,
and never looked up. Their links to other items held here are held here too (materialized-proxies-design §9.9) and
read as local links are; links to what isn't held aren't followed yet.

An item not held here (of a referenced type, or of a placeholder type the source never sent) is read on its own at
its source (reach), with the links asked for on it. A collection projection over a referenced or placeholder type is
run at its source (search): its values are there, not here.

Interim: only an admin's projections look proxies up. Whose grants govern a foreign item's properties (§9) isn't
settled, so nobody else sees more than the empty proxy yet (marked NOT_RESOLVED), and nobody else's search of a lent
type finds anything.

Same place as ProjectedUserInfoEnricher, for the same reason: it crosses partitions (projection, schema, peering).

### `ProxyProjection#reach(UUID, String, UUID, UserGrantsView, boolean, Map)`

References: §11.10

### `ProxyProjection#search(UUID, CollectionProjectionSpec, UserGrantsView, boolean)`

References: §11.12

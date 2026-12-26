# org.ntrloc.graph.inventory.item.projection.lang

Comments moved out of this package's code: the originals of what was cut or reworded there, and pointers into the
design documents. See [the concordance README](../../../../../../README.md).

## ItemBinaryLinkProjectionSpec

### `ItemBinaryLinkProjectionSpec`

References: docs/ntrloc-binary-space-plan.md §5.3

## ItemEdit

### `ItemEdit`

References: docs/ntrloc-schema-evolution-plan.md step 5.7

## LinkProjectionSpec

### `LinkProjectionSpec`

Minimal recursive link-selection spec -- a deliberately narrow subset of the fuller
via/properties/filter/aggregate design sketched in docs/ntrloc-projection-traversal-summary.md,
covering only "name which links to expand, and which of THEIR links to expand in turn." No via
(a map key is always the literal link/perspective name), no properties/filter/aggregate override
-- a requested link still returns all of its own properties, same as today's single-hop default.
null/absent links (the enclosing ProjectionSpec's own field) means "today's behavior, unchanged:
every direct link, one hop." A non-null map means "only these perspectives," recursing into
whichever entries carry their own non-empty links.

## LinkedItemsSpec

### `LinkedItemsSpec`

References: docs/ntrloc-binary-space-plan.md §5.3

## ProjectedConformance

### `ProjectedConformance`

References: docs/ntrloc-schema-evolution-plan.md

## ProjectedItem

### `ProjectedItem`

states is keyed by state machine name (resolved from the register's id-keyed storage at
assembly time -- see RegisterStore's own comments on this), a sibling of properties,
not folded into it: state-machine info is a distinct concept from an item's own properties. Null
(not an empty map) for the common case of an item type with no state machines at all.

displayLabel is always populated (never null in practice) -- computed at assembly time from the
item type's effective display-label pattern (ItemProjectionEngine.computeDisplayLabel), or
the item's own id if no pattern is configured or evaluation failed. Every UI consumer should use
this directly rather than guessing a label from properties.

categories: an admin gets every category on the item; a non-admin gets only the categories they
hold an item:read grant on (the existence of categories they can't read is never disclosed). Since a
non-admin only sees an item at all because one of its categories is granted, this list is
non-empty in practice for them. Currently only populated on the top-level projected item, not on
any item reached through a link's own nested ProjectedItem -- a real follow-up, not an oversight
(the store now returns every linked item's category ids, so it's an assembly change).

createdDate/createdBy read straight off the register row -- that row already carries the
authoritative values (set at staging/commit time by LedgerRegisterCoordinatorImpl, see
RegisterStore.insertItemRow's own comment), so this is never a ledger read at
projection time. createdDate/createdBy never change after the item's first commit, no matter
how many updates follow.

updatedDate/updatedBy are @Nullable and genuinely null for an item that's only ever been
created -- there is no "updated" until a real update happens, not an updated equal to the
item's own creation. Once the item has been updated at least once, they reflect the most
recent update's actor/time, same as createdDate/createdBy do for creation.

createdBy/updatedBy are UserInfo, resolved from the register row's own raw
createdByUserId/updatedByUserId -- RegisterStore populates only the *UserId fields
(register must never import the security partition, directly or via an injected resolver: it
has no way to produce a real UserInfo), leaving createdBy/updatedBy null; ItemReadService
(which already legitimately crosses partition boundaries) resolves them afterward, batched
across the whole page, before anything reaches a controller. createdByUserId/updatedByUserId
are @JsonIgnore -- an implementation seam for that enrichment step, never part of the actual
wire response. updatedBy is additionally null whenever updatedByUserId itself is null.

binaries: the binaries the item holds, by binary link (docs/ntrloc-binary-space-plan.md §5.3), as the caller may read
them; top-level items only for now. Absent where not worked out (a proxy).

displayBinary: the binary the item holds through its type's display binary link, where the caller may read that link
(DisplayBinaries). Absent otherwise.

proxy: only on an item that's a proxy for one held in another domain (peering), saying whether it was looked up
there; see ProjectedProxy and ProxyProjection.

conformance and edit: only on a single-item projection's top-level item (docs/ntrloc-schema-evolution-plan.md decisions
11, 40; collections say nothing of revisions), and absent from the JSON otherwise. A single-item read says what may be
edited in edit, so it carries no permissions.

## ProjectedItemBinaryLink

### `ProjectedItemBinaryLink`

References: docs/ntrloc-binary-space-plan.md §5.3

## ProjectedItemPermissions

### `ProjectedItemPermissions`

edit mirrors ProjectedItem.properties' own nested shape exactly (Map<String,Object>, a leaf
value or a further nested Map) rather than a flat dotted-path list, so a client already walking
properties can walk edit the same way. Each node carries two independently-optional keys:
"scalars" -- a List<String> of this node's own directly-writable scalar leaf names, or the
single literal "*" (never a real property name -- see the property-name grammar) meaning every
scalar leaf at this level is writable; and "groups" -- a Map<String, Object> from a child
property group's name (a trait's contributions appear as a group named for the trait) to its own same-shaped node, present only for a child that has *some*
writable property (scalar or nested) beneath it. A node with neither key is never emitted --
omission from edit means "not writable," the same convention filterPropertiesByReadGrant already
uses for read. Deliberately NOT collapsed further than this (no "groups": "*" shortcut for a
fully-writable subtree, even though the tree-walk needed to discover that is identical either
way) -- a value's shape (string vs. further object) would otherwise depend on how *complete* a
grant happens to be, which is exactly the ambiguity this shape exists to avoid.

No separate admin flag: an admin's edit is the real, fully-enumerated tree (every node's
"scalars" is "*", every group child present), same code path as everyone else -- one shape for
every principal, at the cost of walking (and returning) the whole schema tree even though the
answer is always "everything." Chosen deliberately over a cheaper wildcard/flag shortcut,
consistent with the rest of this design: a value's meaning should never depend on which
principal is asking.

createLinks is a third, independent capability, not part of the edit tree -- it names the link
perspectives (by name) this item type defines that this principal may originate a *new* link
through, from this item, anchored to the item's own category via category_grant_item_item_link_perspective.
can_create (see docs/ntrloc-marker-admin-ui-design-notes.md, the link:create section). Unlike
edit/delete, this has no meaning at all on a link's own permissions (a link doesn't originate
further links) -- it's always null there. Null (not empty) when nothing is creatable, same
omission convention as edit and ProjectedItemState. This is advisory, same as
ProjectedItemState.startable: it tells a client which perspectives are worth trying, not a
guarantee -- an actual link-create mutation still needs a valid, readable target item, which
can't be known generically here (see ItemProjectionEngine.creatableLinkPerspectiveNames).

## ProjectedItemState

### `ProjectedItemState`

The item's runtime relationship to one state machine on its type.
 - active:   currentState set; availableTransitions = the outgoing transitions from that state
             the requesting principal may execute (permission-filtered, not guard-filtered).
 - inactive: currentState null; startable = whether the principal may begin the machine
             (state-machine:start via a category on the item, or admin). Re-entry after END is
             valid, so a previously-ended machine looks identical to a never-started one here.
currentTransition is reserved for the (not-yet-built) in-flight async transition claim.

## ProjectedLink

### `ProjectedLink`

permissions governs the link edge itself (link_property:write -> edit, link:delete -> delete)
-- reuses ProjectedItemPermissions rather than a near-identical twin type since the shape (an
edit tree plus a delete flag) is genuinely the same concept, just resolved from
link_property:write/link:delete grants instead of property:write/item:delete ones. Null both
when the caller's ProjectionSpec didn't ask for permissions at all (the common case -- see
ProjectionSpec.includePermissions) and, within a leaf edit tree, wherever nothing is writable.

createdDate/createdBy/updatedDate/updatedBy describe this LINK itself (same conventions as
ProjectedItem's own fields, see its comment, including updatedDate/updatedByUserId/updatedBy
being null until the link is actually updated) -- not the linked item's own provenance, which
lives on item's own createdDate/createdBy/updatedDate/updatedBy instead. createdBy/updatedBy
are UserInfo, resolved the same way and at the same point (ItemReadService) as ProjectedItem's
own fields -- see that record's comment for why createdByUserId/updatedByUserId exist and are
@JsonIgnore.

conformance: only on a single-item projection's own links, and only when the link is behind its link type's latest
revision (docs/ntrloc-schema-evolution-plan.md step 4.6, decision 11); left out of the JSON otherwise. behind is what
it's made from, read with the link itself: the standing and the link's raw values by property id (never in the JSON,
as createdByUserId isn't; it's resolved into conformance the same way, by ItemReadService).

## ProjectedProxy

### `ProjectedProxy.Status#REACHED`

References: §11.10

## ProjectionSpec

### `ProjectionSpec#properties()`

Dot-notation paths matching the same names ItemDefinitionView.sortableFields already exposes
(e.g. "File.name") -- null returns every property (today's behavior, unchanged); non-null,
even empty, returns only these and nothing else -- same "null means unfiltered, non-null
(including empty) means exactly this" contract links() above already has. Applies only to the
top-level projected item: a linked item reached via links() still returns all of its own
properties regardless of this field -- LinkProjectionSpec has no properties override of its
own (see its own comment on why that's still out of scope).

### `ProjectionSpec#includePermissions()`

Both default to false (null treated the same as false at the point of use -- see
RegisterStore) rather than true: most projections are read-only lookups with no
intent to edit or drive a workflow, and both permissions and state resolution do real work
(a schema-tree walk per item for edit; a category-grant lookup plus per-machine resolution for
states) that a caller who only wants property values shouldn't have to pay for. Applies to
the whole response tree uniformly -- the outer item and every linked item at every nesting
depth -- not configurable per link level; a caller wanting either turns both on for the
whole request.

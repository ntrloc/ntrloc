# org.ntrloc.graph.inventory.item.mutation

Comments moved out of this package's code: the originals of what was cut or reworded there, and pointers into the
design documents. See [the concordance README](../../../../../README.md).

## BinaryLinkMutations

### `BinaryLinkMutations`

References: docs/ntrloc-binary-space-plan.md §5.3

### `BinaryLinkMutations#foreign(UUID, UUID, String, List)`

References: materialized-proxies-design §9.10

## ItemCardinality

### `ItemCardinality`

References: docs/ntrloc-schema-evolution-plan.md

## ItemDeleteCascadeExpander

### `ItemDeleteCascadeExpander`

Expands each ItemDeleteEntry into the full cascade (Section 9 of the ledger design): the
item's own DELETE, a ItemLinkDeleteEntry per link it's currently party to, a BinaryLinkDeleteEntry per binary it
holds, and an empty-diff
ItemUpdateEntry for each surviving connected item -- unless that item is also being deleted
in this same batch, in which case it needs no ripple entry (its own DELETE already
supersedes everything about it, links included).

## ItemRevisions

### `ItemRevisions`

References: docs/ntrloc-schema-evolution-plan.md

## ItemWriteService

### `ItemWriteService`

References: docs/ntrloc-architecture-rationalization.md §5

### `ItemWriteService#validate(MutationRequest, NtrlocPrincipal)`

References: docs/ntrloc-conformance-discussion-notes.md §50

## LedgerRegisterCoordinator

### `LedgerRegisterCoordinator#prepare(List, UUID, UUID, UUID, OffsetDateTime)`

Ledger-only: appends entries as UNCOMMITTED, plus stages the corresponding new register
rows (also UNCOMMITTED) for any create/update entry. Deletes stage nothing here -- they
have no new state to hold, so they're applied directly at commit. actorUserId/createdDate
are a single value for the whole batch (see LedgerStoreWriter.append's own note) --
threaded unchanged into both the ledger entries and the register rows they stage, so a
register row's created_date/updated_date is byte-for-byte identical to the ledger entry
that produced it, not an independently-generated, merely-close timestamp.

impersonatedByUserId: the admin who actually made the change on the actor's behalf, or null when
the actor made it themselves. Recorded on the ledger entries only; the register's
created_by/updated_by stay the actor's.

## LedgerRegisterCoordinatorImpl

### `LedgerRegisterCoordinatorImpl#withConformance(List)`

References: docs/ntrloc-schema-evolution-plan.md

### `LedgerRegisterCoordinatorImpl#prepare(List, UUID, UUID, UUID, OffsetDateTime)`

REQUIRES_NEW on prepare/commit/abort, not the default REQUIRED: each must durably commit (or
roll back) as its own independent database transaction, never silently joining whatever
transaction happened to already be open in the caller. That's the actual defining property of
two-phase commit -- a prepared state has to survive on its own, confirmable or abortable by a
later, separate transaction -- and it was missing before: MutationRequestProcessor.process()
called prepare() then commit() from inside its own single @Transactional method, so both were
just joining that one outer transaction and a crash between them would have rolled back the
"already prepared" work right along with everything else. See the category decision pipeline
design notes for the fuller discussion of why this needed fixing.

### `LedgerRegisterCoordinatorImpl#prepare(List, UUID, UUID, UUID, OffsetDateTime)`

References: docs/ntrloc-pipeline-links-plan.md

### `LedgerRegisterCoordinatorImpl#commit(UUID, UUID)`
At `applyCategories(entries);`

Categories apply last, once the row they attach to is guaranteed to exist in its final
committed form (a fresh create's row, or an update's swapped-in row). Only categoryId
crosses into the register -- ruleId/ruleVersion/reason are attribution, a ledger-only
concern (the register only ever needs "is this category currently applied," never why).
Items only -- categories never apply to links (see ItemLinkCreateEntry/ItemLinkUpdateEntry's own
comments).

## LinkRevisions

### `LinkRevisions`

References: docs/ntrloc-schema-evolution-plan.md

## MutationController

### `MutationController#mutate(MutationRequest, Authentication, String)`

References: docs/ntrloc-principal-enforcement-plan.md

### `MutationController#validate(MutationRequest, Authentication, String)`

References: docs/ntrloc-conformance-discussion-notes.md §50

## MutationGuide

### `MutationGuide`

References: docs/ntrloc-conformance-discussion-notes.md §50

### `MutationGuide.Guidance#edit(UUID, EditInfo)`

References: docs/ntrloc-roles-plan.md E.3

### `MutationGuide.Guidance#warnings(List, List)`

References: docs/ntrloc-roles-plan.md E.1

## MutationRequestProcessor

### `MutationRequestProcessor`

Turns a client-facing MutationRequest -- which speaks only in names (item type, property,
perspective), never internal schema ids -- into concrete LedgerEntry objects (which speak
only in ids), resolving refIds and all name lookups along the way. Drives the result through
the coordinator as one atomic unit.

Validates the whole request before touching anything: every mutation is checked and every
resolvable reference is resolved in one pass, accumulating a ValidationError per bad reference
rather than failing on the first one. If anything failed, MutationValidationException carries
the complete list and the coordinator is never called -- nothing has been written yet at that
point (schema lookups are all against SchemaService's in-memory cache), so there's nothing to
roll back. Permission checks live in this same accumulation (see checkCanCreateItemType and
friends) -- a denial is a mutation rejection like any other, not a separate mechanism.

process() demands a real, non-null principal via @PreAuthorize (see
docs/ntrloc-principal-enforcement-plan.md, Part C) -- this is a top-level component
independently reachable from ItemWriteService, so it carries its own guard. The helpers that
take a principal (processItemCreate here, PropertyValidator's write checks) are only called from
process(), so they take a plain NtrlocPrincipal with no null check of their own.

### `MutationRequestProcessor#validate(MutationRequest, NtrlocPrincipal)`

References: docs/ntrloc-conformance-discussion-notes.md §50

### `MutationRequestProcessor#submit(List, NtrlocPrincipal, boolean)`
At `UUID actorUserId = principal.id();`

principal is non-null here (both callers carry @PreAuthorize) -- this is
also ledger attribution (who made this change), not just a permission-check artifact.
One OffsetDateTime generated here, not left to each write's own NOW(): this exact value
becomes both the ledger entries' created_date and the register rows' resulting
created_date/updated_date (see LedgerRegisterCoordinatorImpl.prepare).

### `MutationRequestProcessor#processTransition(StateTransitionRequest, NtrlocPrincipal)`

References: docs/ntrloc-architecture-rationalization.md §5.2

### `MutationRequestProcessor#refuseReceivedLink(UUID, String, List)`

References: materialized-proxies-design §9.9

### `MutationRequestProcessor#processItemCreate(ItemCreateMutation, String, NtrlocPrincipal, RequestState)`

References: §5.3

### `MutationRequestProcessor#processItemUpdate(ItemUpdateMutation, String, NtrlocPrincipal, RequestState)`

References: docs/ntrloc-roles-plan.md B.3

### `MutationRequestProcessor#processItemDelete(ItemDeleteMutation, String, NtrlocPrincipal, RequestState)`

References: docs/ntrloc-roles-plan.md B.5

### `MutationRequestProcessor#processLinkCreate(ItemLinkCreateMutation, String, NtrlocPrincipal, RequestState)`

References: docs/ntrloc-roles-plan.md B.2

### `MutationRequestProcessor#linkChangeAllowed(NtrlocPrincipal, LinkChangeRequest, String, String, List)`

References: docs/ntrloc-roles-plan.md B.4

### `MutationRequestProcessor#checkCreatorRoles(NtrlocPrincipal, RequestState)`

References: docs/ntrloc-roles-plan.md B.2

### `MutationRequestProcessor.RequestState`

Everything process() accumulates while walking one request.

Perspective cardinality can only be judged once the whole request has been walked: a new
item's minCardinality can only be met by link creates elsewhere in the same request. So
perspectiveDelta accumulates a net change per (item, perspective), and
checkLinkPerspectiveCardinality judges the totals at the end.

### `MutationRequestProcessor#checkLinkPerspectiveCardinality(RequestState)`

Judged only once the whole request has been walked -- see RequestState's comment on why a
per-mutation check can't work for minCardinality. Two passes: the first judges every
perspective some link create/delete in this request actually touched; the second catches a
new item's own perspective that nothing touched at all (zero link creates for it, so it never
becomes a perspectiveDelta key), which would otherwise slip past the first pass entirely.

### `MutationRequestProcessor#checkTouchedPerspectives(RequestState)`

References: docs/ntrloc-schema-evolution-plan.md step 4.4

### `MutationRequestProcessor#checkTouchedPerspectives(RequestState)`

References: docs/ntrloc-schema-evolution-plan.md

## NoOpMutationFilter

### `NoOpMutationFilter`

A mutation describes a *desired* state, not a command to blindly record -- if the system is
already in the state being asked for, there's nothing to do and nothing worth ledgering. This
runs first in LedgerRegisterCoordinatorImpl.prepare(), before cascade expansion and before
pipeline category evaluation: a no-op property "change" must never register as a changed fact for
PipelineCategoryDecisionService's watch-scoped lookup either, or a repeated no-op mutation would
still pay to re-evaluate every pipeline watching that property.

An entry that turns out to have nothing left to do is dropped entirely -- not ledgered as an
empty facet. A request that's entirely no-op still prepares and commits normally (see
LedgerRegisterCoordinatorImpl's own class comment); it just produces zero ledger rows.

ItemCreateEntry/ItemDeleteEntry are never filtered here -- a freshly minted id can't already
equal anything, and "delete an item that's already gone" is a different question this doesn't
attempt to answer.

## PropertyValidator

### `PropertyValidator#checkRequiredItemProperties(UUID, Map, String, List)`

Create only, never called for an update -- an update's own payload is a partial diff (a key
absent from it means "leave alone", not "clear"), so there is nothing to enforce there; an
explicit null on a REQUIRED property would leave the item invalid too, but that is a separate,
not-yet-built concern (PropertyValueValidator.resolvePropertyIds' null branch is the update-clear sentinel and
deliberately never type- or presence-checked). Walks the item type's *full* schema shape, not
just the payload's own keys the way PropertyValueValidator.resolvePropertyIds does -- that is what lets this notice a
REQUIRED property the payload never mentions at all, which resolvePropertyIds structurally
cannot (it only ever iterates keys actually present). Recurses into groups the same way
resolveGroupValue does, so a REQUIRED property nested inside a group is enforced identically to
a top-level one.

### `PropertyValidator#checkItemWrite(UUID, Map, Map, String, List)`

References: docs/ntrloc-schema-evolution-plan.md

### `PropertyValidator#resolveGroupValue(String, AdminPropertyGroupView, Object, Map, List, boolean, Map)`

A group is structure, not a value: its payload is a nested object whose keys are resolved
against the group's *own* children, which is what lets two properties named the same thing
coexist under different groups -- the JSON nesting scopes the lookup. There is deliberately no
way to write to the group itself, so null (which would mean "clear everything under it") is a
validation error; clear the leaves you mean to clear.

## StateTransitionMutationAdvisor

### `StateTransitionMutationAdvisor`

References: docs/ntrloc-architecture-rationalization.md §5.2

### `StateTransitionMutationAdvisor.Changes`

References: §6

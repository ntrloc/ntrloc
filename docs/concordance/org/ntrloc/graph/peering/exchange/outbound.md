# org.ntrloc.graph.peering.exchange.outbound

Comments moved out of this package's code: the originals of what was cut or reworded there, and pointers into the
design documents. See [the concordance README](../../../../../README.md).

Section numbers: §2, §7 and §11.x are in domain-peering-design-summary.md, §9.x in materialized-proxies-design.md
(both in ntrloc-experimental), and §3.x in docs/ntrloc-operational-problems-design.md.

## DeliveryScope

### `DeliveryScope`

References: docs/ntrloc-operational-problems-design.md §3.6

### `DeliveryScope#of(Pending)`

References: §3.7

### `DeliveryScope#choose(List, Instant, int, Set)`

References: §3.7

## LentDefinitions

### `LentDefinitions#itemDefinition(LentType, UUID, List, boolean)`

References: materialized-proxies-design §9.7

### `LentDefinitions#propertyOrigins(List)`

References: §9.8

## OutboundStateStore

### `OutboundStateStore`

References: docs/ntrloc-operational-problems-design.md §3.3

## PeerFailure

### `PeerFailure`

References: docs/ntrloc-operational-problems-design.md §3.3

## PeeringContentOutboxStore

### `PeeringContentOutboxStore`

References: docs/ntrloc-operational-problems-design.md §3.7

## PeeringDispatcher

### `PeeringDispatcher`

Delivery (§11.4; docs/ntrloc-operational-problems-design.md §3.7, core repo): asynchronous, from the outbox, over each
accepted relationship, as a dependency graph sent in parallel. A pass, on a poll and whenever nudged (after a commit,
or when a transfer ends), offers free transfer slots to peers in turn (Transfers: overall, per peer, and one kept
from large files), starting what's ready: for a peer, a delivery of its ready changes (one at a time per relationship,
across the cluster: an advisory lock), and its files' bytes, each on its own, as soon as they're queued. A change
that needs a file waits for its bytes; nothing else does. Each transfer runs on its own (virtual) thread, so a large
file or a slow peer holds up nothing but what depends on it.

The outbox rows of a delivery stay locked for its duration: a batch of changes, which is quick. Files' bytes are sent
with nothing locked but the claim on them.

### `PeeringDispatcher#dispatchOver(OutboundRelationshipRecord, Instant)`

References: §3.3

### `PeeringDispatcher#refused(OutboundRelationshipRecord, Pending, Refused)`

References: §3.4, §3.5

### `PeeringDispatcher#failed(OutboundRelationshipRecord, List, PeerFailure)`

References: §3.3

### `PeeringDispatcher#sendFile(OutboundRelationshipRecord, Unit)`

References: §3.7

## PeeringLookups

### `PeeringLookups`

Answering lookups and searches (§11.9, §11.12), as the source of a relationship: the target asks, signed with the
lookup key it answered the request with, and gets what this domain lent. Only while the relationship is accepted and
lookups were offered; only items of types lent with access (visible: every item of such a type, sent or not, §11.12);
only the properties their type lends. An item gone here, or not visible, is left out; the target shows it
unavailable, or not found.

Links asked for are followed one hop, only along lent link types (every type they lead to visible), and the items they
reach answer with only what their type lends.

A search is a collection projection over a visible type, run here: its filter and sort may only name lent properties
(a filter on an unlent one would let the target guess its values), and it answers with lent properties only.

Each item answered comes with its display binary, if its type has one: the binary it holds through that binary link.
Its content is fetched one item at a time, for a visible item, and only that binary: binary links aren't lent yet, so
nothing else an item holds is reachable.

A display label is this domain's own, computed from the item's full properties: a pattern drawing on a property
that isn't lent would show it there (a gap, §11.6).

## PeeringOutboxObserver

### `PeeringOutboxObserver`

Capture (§11.4): inside the committing transaction, turns this domain's own changes into outbox rows for each
accepted relationship whose lent types they concern. Cheap by design -- no network -- and once the transaction has
committed, nudges the dispatcher so delivery doesn't wait for its next poll. Creates and deletes of lent types' items
(each create as a placeholder or a copy, as its type is lent); for an item sent as a copy, changes to its values too.
No values are written here: they're read when they're sent, so a copy always gets them as they are then.

### `PeeringOutboxObserver#committed(UUID, UUID, List)`

References: §9.9

### `PeeringOutboxObserver#committed(UUID, UUID, List)`

References: operational problems §3.7

### `PeeringOutboxObserver#enqueueItemChange(UUID, Map, LedgerEntry)`

References: §11.13

### `PeeringOutboxObserver#enqueueLinkChange(UUID, Map, Set, LedgerEntry)`

References: §9.10

### `PeeringOutboxObserver#heldThere(UUID, Map, UUID, UUID)`

References: §9.9

## PeeringOutboxStore

### `PeeringOutboxStore.Refused`

References: §3.4, §3.5

### `PeeringOutboxStore#ARRIVING`

References: §3.7

### `PeeringOutboxStore#enqueueSettled(UUID, UUID, UUID)`

References: §3.7

### `PeeringOutboxStore.Sent`

References: §11.13

### `PeeringOutboxStore#lastDefinition(UUID, UUID)`

References: §9.8

### `PeeringOutboxStore#typeStates(UUID)`

References: §11.13

### `PeeringOutboxStore#sentItems(UUID)`

References: §11.13

### `PeeringOutboxStore.LinkEnds`

References: §9.9

### `PeeringOutboxStore.BinaryLinkEnds`

References: §9.10

### `PeeringOutboxStore#typeHoldingBinary(UUID, UUID)`

References: §9.11

### `PeeringOutboxStore.DerivationEnds`

References: §9.11

## PeeringTypeLending

### `PeeringTypeLending`

References: §3, §11.12, §11.13

### `PeeringTypeLending#lendTypes(UUID)`

Reconciles what's been sent of each type (its last type message) with what the relationship lends now -- the same
at acceptance, at startup, and after a change (§11.13): placeholders newly sent go as TYPE_LENT; a type newly
referenced as TYPE_REACHABLE, or, if it was sent as placeholders, as TYPE_WITHDRAWN kept as referenced; a type no
longer lent at all as TYPE_WITHDRAWN. Then link types between lent types: any not sent yet, and any touching a type
just lent again (the target may have removed it with a withdrawn type; it makes each once).

### `PeeringTypeLending#lendTypes(UUID)`

References: §9.7

### `PeeringTypeLending#reference(Reconciliation, AdminItemDefinitionView, Sent)`

References: §9.7

### `PeeringTypeLending#redefineIfChanged(UUID, AdminItemDefinitionView, LentType, boolean, List)`

References: §9.8

### `PeeringTypeLending#onSchemaApplied(SchemaAppliedEvent)`

References: §9.8

### `PeeringTypeLending#backfillBinaryLinks(UUID)`

References: §9.10

### `PeeringTypeLending#sentBinaryLink(BinaryLinkEnds)`

References: §9.10

### `PeeringTypeLending#provenanceOf(BinaryProvenance)`

References: §9.11

### `PeeringTypeLending#sendBinaryLink(UUID, UUID, UUID, UUID, UUID, UUID)`

References: §9.10

### `PeeringTypeLending#sendDerived(UUID, UUID, UUID)`

References: §9.11

### `PeeringTypeLending#sentDerivation(UUID, DerivationEnds)`

References: §9.11

### `PeeringTypeLending#onBinaryLinked(BinaryLinked)`

References: §9.11

### `PeeringTypeLending#onBinaryDescribed(BinaryDescribed)`

References: §9.10

### `PeeringTypeLending#backfillLinks(UUID)`

References: §9.9

### `PeeringTypeLending#sentLink(LinkEnds)`

References: §9.9

### `PeeringTypeLending#copiesDefinitionOf(AdminSchemaView, AdminItemDefinitionView)`

References: §9.7

### `PeeringTypeLending#copiesDefinitionOf(AdminSchemaView, AdminItemDefinitionView)`

References: §9.10

## Transfers

### `Transfers`

References: docs/ntrloc-operational-problems-design.md §3.7

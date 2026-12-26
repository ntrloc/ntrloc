# org.ntrloc.graph.peering.exchange.inbound

Comments moved out of this package's code: the originals of what was cut or reworded there, and pointers into the
design documents. See [the concordance README](../../../../../README.md).

Section numbers: §2, §7 and §11.x are in domain-peering-design-summary.md, §9.x in materialized-proxies-design.md
(both in ntrloc-experimental), and §3.x in docs/ntrloc-operational-problems-design.md.

## HeldCopies

### `HeldCopies`

References: docs/materialized-proxies-design.md §9

### `HeldCopies#receiveType(ForeignOrigin, LentType, NtrlocPrincipal)`

References: materialized-proxies-design §9.7, §9.8

### `HeldCopies#receiveLink(ForeignOrigin, ForeignOrigin, String, ForeignOrigin, String, NtrlocPrincipal)`

References: materialized-proxies-design §9.9

### `HeldCopies#holdsContent(String, SentBinary)`

References: §9.10

### `HeldCopies#receiveDerivation(ForeignOrigin, SentDerivation, NtrlocPrincipal)`

References: §9.11

## InboundContentService

### `InboundContentService`

References: §9.10

### `InboundContentService#missingContent(InboundRelationshipRecord, List)`

References: §9.10

### `InboundContentService#receiveContent(InboundRelationshipRecord, SentBinary, InputStream)`

References: §9.10

## InboundDeliveryService

### `InboundDeliveryService`

References: §11.7, docs/ntrloc-operational-problems-design.md §3.6

## InboundMessageApplier

### `InboundMessageApplier`

References: §11.7

### `InboundMessageApplier#apply(UUID, Message, NtrlocPrincipal)`

References: §9.10

### `InboundMessageApplier#receiveCopy(ForeignOrigin, UUID, Message, NtrlocPrincipal)`

References: operational problems §3.7

### `InboundMessageApplier#redefine(UUID, ForeignOrigin, LentType, NtrlocPrincipal)`

References: §9.8

### `InboundMessageApplier#lendFlat(ForeignOrigin, LentType, LentKind)`

References: §9.8

## InboundRefusalService

### `InboundRefusalService`

References: docs/ntrloc-operational-problems-design.md §3.9

## InboundStateStore

### `InboundStateStore#appliedAmong(UUID, Collection)`

References: docs/ntrloc-operational-problems-design.md §3.6

## JournalRegisterCoordinator

### `JournalRegisterCoordinator`

The journal's counterpart to LedgerRegisterCoordinator: the only component that writes proxies into the register,
keeping the journal, the register and the origin mappings consistent. Where the ledger side is two-phase (a local
write is prepared, then committed, resumably), this is single-phase: each call is one transaction -- the journal
entry, the register row, and the origin mapping together, or none of them.

Proxies only. Links, including links to proxies, are this domain's own facts and always go through the ledger.

### `JournalRegisterCoordinator#receiveTypeAgain(ForeignOrigin, CreateItemDefinitionMutation, LentKind)`

References: §11.13

### `JournalRegisterCoordinator#receiveTrait(ForeignOrigin, CreateTraitDefinitionMutation)`

References: materialized-proxies-design §9.7

### `JournalRegisterCoordinator#recordPropertyOrigins(Map)`

References: §9.8

### `JournalRegisterCoordinator#changeKind(UUID, LentKind)`

References: §11.13

### `JournalRegisterCoordinator#receiveLink(LinkReceived, UUID)`

References: §9.9

### `JournalRegisterCoordinator#receiveBinaryLink(BinaryLinkReceived, UUID)`

References: §9.10

## LentBinaryLink

### `LentBinaryLink`

References: materialized-proxies-design §9.10

## LentSchemaGuard

### `LentSchemaGuard`

References: materialized-proxies-design §9.8

### `LentSchemaGuard#ownBinaryLinks(Map)`

References: §9.10

## PeeringBinaryController

### `PeeringBinaryController`

The display binary of an item looked up at a source (§11.10) -- a cover image, a barcode -- fetched from the source by
this domain, signed with the relationship's lookup key, and passed on. Projections point display binaries here
(PeeringProxyResolver), so a user's browser only ever talks to this domain: the source answers this domain alone,
checks the item is one the target may see, and serves only the binary the item holds through its display binary
link. Admins only, as lookups are (§11.6).

## PeeringOriginWriter

### `PeeringOriginWriter#recordTypeOrigin(UUID, ForeignOrigin, LentKind)`

References: §11.12

### `PeeringOriginWriter#setTypeKind(UUID, LentKind)`

References: §11.13

### `PeeringOriginWriter#remapTypeOrigin(ForeignOrigin, UUID, LentKind)`

References: §11.13

### `PeeringOriginWriter#recordTraitOrigin(UUID, ForeignOrigin)`

References: §9.7

### `PeeringOriginWriter#recordPropertyOrigin(UUID, ForeignOrigin)`

References: §9.8

### `PeeringOriginWriter#recordLinkOrigin(UUID, ForeignOrigin)`

References: §9.9

## PeeringProxyResolver

### `PeeringProxyResolver`

Looking up and searching, as the target of a relationship, what it may see over it (§7, §11.9, §11.12): the
starter's projections ask for a source's proxies once per projection, with the links to follow from them; this signs
one lookup per (up to) PeeringLookups.MAX_ITEMS of them with the relationship's lookup key and sends it to the URL the
source gave. Items not held here are read the same way (reach), and a collection projection over a lent type is sent
as a search. Kept short: a projection waits on it, and one that can't be answered quickly shows its proxies as
unavailable rather than holding the read up.

What comes back is named in local terms -- each item's type by its lent type's name here, and its display binary's
url pointing at this domain (PeeringBinaryController), which fetches the content from the source: a user's browser
never talks to the source. The starter decides which items are proxies held here.

## PeeringReceiverController

### `PeeringReceiverController`

What peers call (§2, §11.7). Every answer is signed, by PeeringResponseSigning. Authenticated by signature alone -- PeeringAutoConfiguration's security chain lets
/peering/** past the starter's login -- against the public key held for the relationship the request names:
  requests   ask for a relationship (signed with the key it carries, which proves only that the sender holds it)
  status     how a relationship stands; any status, so a requester learns of acceptance, rejection or revocation;
             and each side's name and URL, as they are now (Delivery.Identity)
  lookups    the target asking for items it may see, signed with its lookup key, if lookups were offered (§11.9)
  searches   the target searching a type it may see, signed the same way (§11.12)
  changes    the source proposing new grants for an accepted relationship (§11.13); status answers the decision
  deliveries messages over an accepted relationship, applied by InboundDeliveryService

### `PeeringReceiverController#contentNeeded(String, long, String, String)`

References: §9.10

### `PeeringReceiverController#contents(String, long, String, String, HttpServletRequest)`

References: §9.10

## ProxyReceiver

### `ProxyReceiver#receiveLentType(ForeignOrigin, CreateItemDefinitionMutation)`

References: §3

### `ProxyReceiver#receiveLentType(ForeignOrigin, CreateItemDefinitionMutation, LentKind)`

References: §11.12

### `ProxyReceiver#lendType(ForeignOrigin, CreateItemDefinitionMutation, LentKind, Map)`

References: §9.8, §9.7

### `ProxyReceiver#lendType(ForeignOrigin, CreateItemDefinitionMutation, LentKind, Map)`

References: §11.13

### `ProxyReceiver#receiveLentTrait(ForeignOrigin, CreateTraitDefinitionMutation)`

References: materialized-proxies-design §9.7

### `ProxyReceiver#lendTrait(ForeignOrigin, CreateTraitDefinitionMutation, Map)`

References: §9.8

### `ProxyReceiver#redefineTrait(String, AdminTraitDefinitionView, CreateTraitDefinitionMutation, Map)`

References: §9.8

### `ProxyReceiver#redefineType(String, UUID, CreateItemDefinitionMutation, Map)`

References: §9.8

### `ProxyReceiver#reconcileProperties(Changing, List, List, Map)`

References: §9.8

### `ProxyReceiver#fillIn(UUID, CreateItemDefinitionMutation)`

References: §9.7

### `ProxyReceiver#withdraw(ForeignOrigin, LentKind, NtrlocPrincipal)`

References: §11.13

### `ProxyReceiver#withdrawReceived(ForeignOrigin, LentKind, NtrlocPrincipal)`

References: §9.7

### `ProxyReceiver#tidy(String, UUID, List)`

References: §9.7

### `ProxyReceiver#lendBinaryLinks(UUID, List, String, NtrlocPrincipal)`

References: materialized-proxies-design §9.10

### `ProxyReceiver#removeLinks(UUID, NtrlocPrincipal)`

References: §9.9, §9.10

### `ProxyReceiver#receiveLink(ForeignOrigin, UUID, UUID, UUID, UUID, NtrlocPrincipal)`

References: materialized-proxies-design §9.9

### `ProxyReceiver#receiveBinaryLink(ForeignOrigin, ForeignOrigin, String, UUID, NtrlocPrincipal)`

References: materialized-proxies-design §9.10

### `ProxyReceiver#removeBinaryLink(ForeignOrigin, NtrlocPrincipal)`

References: §9.10

### `ProxyReceiver#removeLink(ForeignOrigin, NtrlocPrincipal)`

References: §9.9

### `ProxyReceiver#release(String, NtrlocPrincipal)`

References: §6

### `ProxyReceiver#releaseReceived(String, NtrlocPrincipal)`

References: §9.7

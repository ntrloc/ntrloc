# org.ntrloc.graph.configuration.peering

Comments moved out of this package's code: the originals of what was cut or reworded there, and pointers into the
design documents. See [the concordance README](../../../../README.md).

## PeerPrincipals

### `PeerPrincipals`

References: docs/domain-peering-design-summary.md §11.5

## PeeringAdminController

### `PeeringAdminController.Overview`

References: §11.12

### `PeeringAdminController.NewRelationship`

References: §11.9

### `PeeringAdminController#propose(UUID, Change, Authentication)`

References: §11.13

## PeeringAdminViews

### `PeeringAdminViews.PeerView`

References: §3.3

### `PeeringAdminViews.ProblemsPointer`

References: operational problems §3.9

### `PeeringAdminViews.Arriving`

References: operational problems §3.7

## PeeringLendingService

### `PeeringLendingService`

What a relationship lends, and what may be lent (§11.12, §11.13): each relationship's grants in §11.12's terms, as
asked for or as in force here; the types whose items a peer may see, and the links it may follow; what this domain
may lend, what lending a type as copies brings with it, and whether a set of grants holds together.

### `PeeringLendingService#lendsOf(UUID)`

What a relationship lends, one Lend per type, in §11.12's terms: as chosen when it was asked for, a pre-§11.12 choice
(types with links to follow) read as placeholders and referenced types, or (asked for before any choice) the
configured types as placeholders. Every one with access.

### `PeeringLendingService#normalized(List)`

A pre-§11.12 Lend (no send, links to follow): its type as placeholders, the types its links reach as referenced.

### `PeeringLendingService#validate(List)`

Checks lends against this domain's schema and §11.12's rules, as an admin chose them: each type its own, once;
something sent or accessible; placeholders and referenced types (sent as nothing) accessible, since otherwise the
target could never see them. Copies (MATERIALIZED) may be sent with or without access; whether the target can hold
them is the target's to say, and it refuses a request or change lending copies it can't hold.

### `PeeringLendingService#checkCopiesBringTheirSupertypes(List)`

References: §9.7

### `PeeringLendingService.Brought`

References: §9.7

### `PeeringLendingService#lendsInForce(InboundRelationshipRecord)`

What the relationship lends, in §11.12's terms. One asked for before them (types with links to follow, or no choice
at all) says nothing of the types its links reach, which only the source knows: it's read from what's held here,
each lent type as what it's held as.

## PeeringMaintenanceStore

### `PeeringMaintenanceStore`

References: docs/ntrloc-operational-problems-design.md §3.3

## PeeringRelationshipService

### `PeeringRelationshipService#decideChange(UUID, boolean, UUID)`

References: §11.13

### `PeeringRelationshipService#revocationPreview(UUID)`

References: §11.8

### `PeeringRelationshipService#revoke(UUID, NtrlocPrincipal)`

References: §11.8

## PeeringRelationshipStore

### `PeeringRelationshipStore.Proposal`

References: §11.13

### `PeeringRelationshipStore.ChangeHere`

References: §9.8

### `PeeringRelationshipStore#propose(UUID, UUID, List, UUID)`

References: §11.13

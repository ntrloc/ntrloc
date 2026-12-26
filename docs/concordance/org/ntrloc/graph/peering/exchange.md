# org.ntrloc.graph.peering.exchange

Comments moved out of this package's code: the originals of what was cut or reworded there, and pointers into the
design documents. See [the concordance README](../../../../README.md).

Section numbers: §2, §7 and §11.x are in domain-peering-design-summary.md, §9.x in materialized-proxies-design.md
(both in ntrloc-experimental), and §3.x in docs/ntrloc-operational-problems-design.md.

## Delivery

### `Delivery`

References: §11.4, §11.7

### `Delivery.Kind`

References: §11.12, §11.10, §11.13, materialized-proxies-design §9.8

### `Delivery.Kind#ITEM_SETTLED`

References: operational problems §3.7

### `Delivery.Batch`

References: docs/ntrloc-operational-problems-design.md §3.6

### `Delivery.Message`

References: §3.7

### `Delivery.SentBinary`

References: materialized-proxies-design §9.10

### `Delivery.SentBinary#derived()`

References: §9.11

### `Delivery.SentProvenance`

References: §9.11

### `Delivery.SentDerivation`

References: §9.11

### `Delivery.SentLink`

References: materialized-proxies-design §9.9

### `Delivery.Withdrawal`

References: §11.13

### `Delivery.ChangeRequest`

References: §11.13

### `Delivery.Send`

References: §11.12

### `Delivery.Lend`

References: §11.12, §11.10

### `Delivery.Lend#legacy()`

References: §11.12

### `Delivery.LentType`

References: materialized-proxies-design §9.7

### `Delivery.LentSupertype`

References: §9.7

### `Delivery.LentTrait`

References: §9.7

### `Delivery.LentProperty`

References: §9.8

### `Delivery.RelationshipRequest`

References: §11.9

### `Delivery.RelationshipResponse`

References: materialized-proxies-design §9.3

### `Delivery.Lookup`

References: §11.9, §11.10

### `Delivery.Search`

References: §11.12

## InboundHandshake

### `InboundHandshake`

The receiving side of a relationship (§2, §11.7). A request is unauthenticated by nature -- nothing is known about
the sender yet -- so it proves only that the sender holds the key it sent (it's signed with it). It's held as
pending, and nothing it carries is used, until an admin here accepts it, having checked the fingerprint with the
requester's admin by some other means: that check is what establishes who the key belongs to. The id minted here is
the relationship's from then on; a rejected or revoked relationship's id never works again (asking again mints a
new one), so revoking also gives back everything received over it.

Every request gets a key pair made here for this domain's side of the relationship (the target key), now rather
than at acceptance, so the answer carries its public half and both admins can compare both fingerprints before
deciding. Its private half signs everything this domain says over the relationship: its answers to the source
(PeeringResponseSigning), which the source refuses unless they're signed with it, and its lookups, if the source
offered them (§11.9). It stays as long as the relationship does, finished or not: a finished relationship's status
is still answered, signed, so its source can trust that it's over.

Names and URLs: a source's status check tells this domain what it calls itself now (and its URL, if it answers
lookups), which is taken; the answer tells it the same of this domain (Delivery.Identity).

### `InboundHandshake#receiveChange(InboundRelationshipRecord, String)`

References: §11.13

### `InboundHandshake#refuseCopiesUnlessHeld(String, List)`

Copies are held only by a domain able to hold them (HeldCopies, materialized-proxies-design.md §9): one that isn't
says so up front, before anything's asked of its admin, rather than accepting what it would then refuse to apply.

## OutboundHandshake

### `OutboundHandshake`

The requesting side of a relationship (§2, §11.7). Asking: a key pair is made for this relationship alone, and the
target is sent this domain's name and the public key, signed with the private one (which proves this domain holds it,
not who this domain is -- that's what the fingerprint check between admins is for). The target answers with the id
it minted for the relationship; from then on that id is how both sides refer to it.

Learning the answer: the target never contacts this domain (only the source of a relationship initiates anything,
§2), so this domain asks -- a signed status check, repeated while the request is pending, and now and then once
it's accepted, to notice a revocation even when there's nothing to deliver. Once accepted, the types this domain
lends are queued for the target. Once it's rejected or revoked -- final either way -- the private key is deleted and
whatever was queued dropped; the relationship stays, as history.

The target's key: the target answers a request with the public half of a key pair it made for the relationship, and
signs that answer with it, and every answer after it (PeeringClient checks each one). Both fingerprints are
compared by the admins before anyone accepts.

Lookups (§11.9): the request may also let the target look up, live, what's sent over the relationship -- what makes
an empty proxy worth having. It carries where this domain answers them (its URL, PeeringSelfService); the target signs
its lookups with the same target key.

Names and URLs: every status check tells the target what this domain calls itself now (and its URL, if it answers
lookups), and the target's signed answer says the same of it, which this domain takes. So a change on either side
reaches the other at its next check; one made here is checked at once, for every open relationship.

Changing what's lent (§11.13): an accepted relationship's grants change by consensus. This domain proposes the new
grants (checked as a request's are), the target's admin accepts or declines, and this domain learns which through the
same status check -- asked as often as for a pending request while a change is pending. Once accepted, the proposal
is the relationship's grants, and what's been sent is reconciled with them, through the delivery stream.

### `OutboundHandshake#request(String, boolean, List, UUID)`

Lookups are offered whenever a type is lent with access (§11.12): seeing its items here is what they're for.

### `OutboundHandshake#propose(UUID, List, UUID)`

References: §11.13

### `OutboundHandshake#onSelfChanged(Changed)`

A new name or URL here: every open relationship's target hears it now, not at its next check. Off the admin's
request, since each is a round trip to a peer.

### `OutboundHandshake#learnDecision(OutboundRelationshipRecord, Map)`

The target's decision on the change pending, if it's made one (§11.13). Accepted: the change is the relationship's
grants, and what's been sent is reconciled with them. True if there's something new to deliver.

### `OutboundHandshake#checkRequested()`

Pending requests, and accepted relationships with a change pending: both await a decision there.

## PeeringAutoConfiguration

### `PeeringAutoConfiguration#peeringProxyResolver(PeeringRelationshipService, PeeringClient, PeeringOrigins, SchemaService, ObjectMapper)`

References: §7, §11.9

## PeeringCleanup

### `PeeringCleanup`

Finishing what a finished relationship left behind (§11.8), at startup. Both cleanups are safe to repeat, so whatever
an interruption -- a crash, a restart, a delivery racing a revocation -- left undone is done here:
  revoked relationships this domain received over: what was received is given back (ProxyReceiver.release), as the
    admin who revoked it where that user still exists, else as the relationship's own service user;
  finished relationships this domain sent over: the private key and anything still queued are deleted.

## PeeringClient

### `PeeringClient`

Every request this domain makes to a peer: signed over its subject (a relationship id, or REQUEST_SUBJECT), its
timestamp and its body. The only place this module talks to another domain.

Every answer is checked against the key this domain holds for that peer (RequestSigning.verifyResponse): signed with
it, as the answer to this very request, unchanged. One that isn't -- unsigned, signed with another key, altered on the
way, or an old answer replayed -- is refused here, as UnverifiedResponse, and never reaches the caller: it's treated
as no answer, like a peer that couldn't be reached. The one exception is the answer to a request for a relationship,
which carries the key it's signed with: postForKey returns it unchecked, for the caller to check against that key.

### `PeeringClient#CONTENT_HEADER`

References: §9.10

### `PeeringClient#postContent(String, String, String, PrivateKey, PublicKey, String, InputStream)`

References: materialized-proxies-design §9.10

## PeeringProblems

### `PeeringProblems`

Peering's problems, on the Operations screen (docs/ntrloc-operational-problems-design.md §3, core repo), computed
from what's stored, never stored themselves.

<p>As a source: the peer level (§3.3): a peer that can't be reached (once it's lasted long enough to be more than a
blip), one down for maintenance (a notice, at once), one that doesn't recognise this domain; each pre-empts
everything else to that peer. The type level (§3.4): a type the target refused, held with whatever depends on it. The
item level (§3.5): items of a type refused for one reason, grouped; pre-empted by their type being held. Each is a
problem at once when the refusal is definite, or when an unexpected failure persists: refused
{@value #PERSISTS_AFTER_ATTEMPTS} times over at least {@code ntrloc.peering.failing-after}.

<p>As a target: what it refused definitely from a source, by type and by items of a type; no actions, as it can't
resend, but its admin may be the one to fix the cause.

### `PeeringProblems#guidance(Reason, String, String, String)`

What the reason means, and who can act: the target's admin, this domain's, or either (§3.4).

### `PeeringProblems#allRefused()`

Refused changes, and files that can't be sent (§3.7), which are item-level as a change about the item is.

## PeeringProperties

### `PeeringProperties`

ntrloc.peering.*: how peering runs here. This domain's name and URL aren't among them: an admin sets those on the
Peering screen (PeeringSelfService). lend-types: what a relationship asked for before lends were chosen per
relationship (§11.12) lends.

unreachable-after: how long a peer can't be reached before that's a problem (docs/ntrloc-operational-problems-design.md
§3.3, core repo), so a blip or a restart of the other side raises nothing; five minutes unless set.
failing-after: how long a change can keep failing unexpectedly (after a few tries) before that's a problem; five minutes unless set.
transfers, transfers-per-peer, small-binary: how many transfers (a batch of changes, or a binary) go at once from this
node, overall and to one peer, of which one is kept from binaries of small-binary or more (docs/ntrloc-operational-problems-design.md
§3.7); 16, 4 and 10MB unless set.

## PeeringResponseSigning

### `PeeringResponseSigning`

Signs every answer this domain gives a peer (RequestSigning.signResponse), whatever it is -- an error included -- with
this domain's own key for the relationship the request names: the target's key for what a source asks of its target
(requests, status, changes, deliveries), the source's key for what a target asks of its source (lookups, searches,
binaries). The whole answer is held until it's complete, so its signature covers every byte of it.

An answer about no relationship this domain knows (an unknown id) can't be signed, and goes unsigned: the asker
refuses it, as it would any unverifiable answer. A request for a relationship names none yet: the controller says
which one it created (RESPONDING_FOR), and the answer is signed with that one's new target key.

## RequestSigning

### `RequestSigning`

References: §2, §11.7

### `RequestSigning#generateKeyPair()`

References: §2

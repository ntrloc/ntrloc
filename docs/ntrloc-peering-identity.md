# Peering: always on, named on the Peering screen

2026-12-23. Before this, peering existed only in a domain with `ntrloc.peering.domain` set (and `ntrloc.peering.url`
for lookups); without it there was no Peering screen and no peering endpoints.

## Now

- **Always on.** Every domain has peering's beans and endpoints, and the admin UI always offers the Peering screen.
  `NoPeeringAutoConfiguration` is gone.
- **Name and URL set by an admin** (`PeeringSelfService`, `peering_self`), not in YAML: what this domain calls itself to
  peers, and where they reach it. `ntrloc.peering.domain` and `ntrloc.peering.url` no longer exist; the other
  `ntrloc.peering.*` settings (tuning, `lend-types`) stay.
- **Peers need both.** Until both are set, asking for a relationship is refused (409), a request from another domain is
  refused (409), and `/peering/v1/about` answers 404.
- **Changed, not removed, while open.** While any relationship is open (outbound REQUESTED or ACCEPTED, inbound PENDING
  or ACCEPTED) the name and URL can be changed but not removed. Rejected and revoked relationships don't count: nothing
  more goes over them (revoking removes what was received, locally, without contacting the peer).

## Telling peers

Both sides learn the other's current name and URL in the status checks that already go between them (only the source
calls; the target answers), signed either way (`Delivery.Identity`):

- The source's check carries its name, and its URL if it answers lookups over that relationship. The target takes them.
- The target's answer carries its name and URL. The source takes them, the URL included: it reaches the target there
  from then on.
- A change here checks every open outbound relationship at once; a target hears from its sources at their next check
  (every minute when accepted, every few seconds while a request or change is pending).
- Each relationship records what its peer last heard (`told_name`, `told_url`); the Peering screen says when a peer
  hasn't heard the current values yet, so the old URL can be kept working until each has.
- A target that moved before its source heard can be given its URL by hand (`PUT /api/admin/peering/outbound/{id}/url`,
  "Change URL" on the screen).

Older peers send and expect neither; they keep working, without hearing changes.

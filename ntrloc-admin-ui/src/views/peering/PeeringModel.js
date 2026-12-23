/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
// Shapes the peering overview for the screen: what each status means to an admin, in each direction, and what can be
// done about it. Plain data in, plain data out.

const OUTBOUND = {
  REQUESTED: { label: 'Waiting for their decision', tone: 'waiting' },
  ACCEPTED: { label: 'Accepted', tone: 'good' },
  REJECTED: { label: 'Rejected', tone: 'bad' },
  REVOKED: { label: 'Revoked by them', tone: 'bad' },
}

const INBOUND = {
  PENDING: { label: 'Needs your decision', tone: 'waiting' },
  ACCEPTED: { label: 'Accepted', tone: 'good' },
  REJECTED: { label: 'Rejected', tone: 'bad' },
  REVOKED: { label: 'Revoked', tone: 'bad' },
}

function when(instant) {
  return instant ? new Date(instant).toLocaleString() : null
}

function by(name) {
  return name ? ` by ${name}` : ''
}

const FINISHED = new Set(['REJECTED', 'REVOKED'])

// What was seen of a peer that can't be reached, in words (docs/ntrloc-operational-problems-design.md §3.3, core repo).
export const OBSERVED = {
  NAME_NOT_FOUND: 'Its address can’t be found',
  CONNECTION_REFUSED: 'Nothing answers at its address',
  TIMED_OUT: 'No answer in time',
  GATEWAY_ERROR: 'Something in front of it answers, it doesn’t',
  CERTIFICATE: 'Its certificate isn’t accepted',
  OTHER: 'It doesn’t answer as it should',
}

// Copies arriving from a source, not shown to people until all of each has (a video and its renditions, say).
export function arrivingText(arriving, name) {
  if (!arriving?.items) return null
  const items = arriving.items === 1 ? '1 item' : `${arriving.items} items`
  return `${items} arriving from ${name}, not shown until all of ${arriving.items === 1 ? 'it has' : 'each has'} arrived (since ${when(arriving.since)})`
}

export function waitingText(count) {
  if (!count) return 'Nothing waiting to go'
  return count === 1 ? '1 change waiting to go' : `${count} changes waiting to go`
}

// How sending to an accepted peer is going: nothing to say if all's well and nothing's waiting; else what's in the
// way, if anything, since when, and when it's next tried.
// The pointer to a relationship's problems on Operations (operational problems design §3.9, core repo): said here, shown
// there. Only alerts: a notice (down for maintenance) is said by the delivery line already. When the delivery line
// says what's wrong (the peer can't be reached), the pointer adds only where to see it.
export function pointerFor(problems, relationshipId, held, saidAlready) {
  if (!problems?.alerts) return null
  const more = problems.alerts > 1 ? ` (and ${problems.alerts - 1} more)` : ''
  return {
    text: saidAlready ? null : `${held}: ${problems.headline ?? 'see what'}${more}.`,
    to: `/operations?peer=${relationshipId}`,
  }
}

function deliveryFor(o) {
  if (o.status !== 'ACCEPTED') return null
  const peer = o.peer
  if (!peer) return o.waiting > 0 ? { tone: 'waiting', text: `Sending: ${waitingText(o.waiting).toLowerCase()}` } : null
  const waiting = waitingText(o.waiting)
  switch (peer.state) {
    case 'MAINTENANCE': {
      const until = peer.maintenanceUntil ? ` until ${when(peer.maintenanceUntil)}` : ''
      const note = peer.maintenanceNote ? `: “${peer.maintenanceNote}”` : ''
      return { tone: 'waiting', text: `Down for maintenance${until}${note}. ${waiting}; they go once it’s back.` }
    }
    case 'NOT_RECOGNISED':
      return { tone: 'bad', text: `It hasn’t recognised this domain since ${when(peer.since)}: its admin and you need to sort it out. ${waiting}.` }
    default: {
      const detail = peer.detail ? ` (${peer.detail})` : ''
      return {
        tone: 'bad',
        text: `Can’t reach it since ${when(peer.since)}: ${OBSERVED[peer.observed] ?? 'it doesn’t answer'}${detail}. ${waiting}. Trying again ${when(peer.nextTry)}.`,
      }
    }
  }
}

// Peering down here for maintenance, if it is: since when, by whom, until when, and what peers are told.
function maintenanceFor(m) {
  if (!m) return { on: false }
  return { on: true, since: `${when(m.since)}${by(m.setBy)}`, until: m.until ? when(m.until) : null, note: m.note ?? null }
}

// Lookups (§11.9, §11.12): whether the receiving domain may see, live, what's lent with access -- reading and searching
// it at the source.
function lookupsFor(offered, direction, sourceUrl) {
  if (!offered) return { offered: false, summary: direction === 'outbound' ? "They can't see anything here, live" : "Can't see anything there, live" }
  return {
    offered: true,
    summary: direction === 'outbound' ? 'They may see what’s lent with access, live' : `May see what’s lent with access, live, at ${sourceUrl}`,
  }
}

// Active relationships in each direction; finished ones (rejected or revoked, which are final) together, newest first,
// as history.
export function shapeOverview(overview) {
  const outbound = overview.outbound.map((o) => ({
      id: o.relationshipId,
      name: o.targetName,
      url: o.targetUrl,
      // Each side signs with its own key for the relationship; both admins compare both fingerprints.
      ourFingerprint: o.fingerprint,
      theirFingerprint: o.targetFingerprint,
      status: o.status,
      ...OUTBOUND[o.status],
      requested: `${when(o.requestedAt)}${by(o.requestedBy)}`,
      lastChecked: when(o.lastCheckedAt),
      checkError: o.lastCheckError,
      lookups: lookupsFor(o.lookupsOffered, 'outbound'),
      lends: describeLends(o.lends),
      rawLends: o.lends ?? [],
      grants: grantRows(o.lends),
      canEdit: o.status === 'ACCEPTED',
      holdsCopies: o.targetHoldsCopies ?? null,
      proposal: proposalFor(o.proposal, o.lends, 'outbound'),
      direction: 'Sending to',
      changedAt: o.statusChangedAt,
      delivery: deliveryFor(o),
      pointer: pointerFor(o.problems, o.relationshipId, 'Changes held up', Boolean(o.peer)),
      // Checked at once after a change here, and every minute.
      notHeard: o.upToDate === false ? 'It hasn’t heard this domain’s new name or URL yet.' : null,
      canMove: !FINISHED.has(o.status),
    }))
  // Pending first: they're the ones waiting on someone here.
  const inbound = [...overview.inbound]
      .sort((a, b) => (b.status === 'PENDING') - (a.status === 'PENDING'))
      .map((i) => ({
        id: i.relationshipId,
        name: i.requesterName,
        ourFingerprint: i.targetFingerprint,
        theirFingerprint: i.fingerprint,
        status: i.status,
        ...INBOUND[i.status],
        requested: when(i.requestedAt),
        decided: i.decidedAt ? `${when(i.decidedAt)}${by(i.decidedBy)}` : null,
        lastReceived: when(i.lastReceivedAt),
        canDecide: i.status === 'PENDING',
        canRevoke: i.status === 'ACCEPTED',
        lookups: lookupsFor(i.lookupsOffered, 'inbound', i.sourceUrl),
        lends: describeLends(i.lends),
        grants: grantRows(i.lends),
        changesHere: (i.changesHere ?? []).map((c, n) => ({ key: `${c.changedAt}-${n}`, description: c.description, when: when(c.changedAt) })),
        arriving: arrivingText(i.arriving, i.requesterName),
        pointer: pointerFor(i.problems, i.relationshipId, 'Changes refused here', false),
        proposal: proposalFor(i.proposal, i.lends, 'inbound'),
        // It hears at its next status check: within a minute, or seconds while a request or change is pending.
        notHeard: i.upToDate === false ? 'It hasn’t heard this domain’s new name or URL yet; it will when it next checks in.' : null,
        direction: 'Receiving from',
        changedAt: i.decidedAt,
      }))
  return {
    domain: overview.domain,
    url: overview.url,
    // Peers can be set up only once this domain has both; while any relationship is open they can't be removed.
    ready: Boolean(overview.domain && overview.url),
    removable: overview.removable,
    lendable: overview.lendable,
    brought: overview.broughtByCopies ?? {},
    maintenance: maintenanceFor(overview.maintenance),
    outbound: outbound.filter((r) => !FINISHED.has(r.status)),
    inbound: inbound.filter((r) => !FINISHED.has(r.status)),
    past: [...outbound, ...inbound]
      .filter((r) => FINISHED.has(r.status))
      .sort((a, b) => String(b.changedAt).localeCompare(String(a.changedAt))),
  }
}

// What a relationship lends, in words (§11.12): "Product (placeholders); Cover (referenced)". One asked for before
// that names links to follow: "Product (following cover, barcode)".
export function describeLends(lends) {
  if (lends == null) return null
  if (lends.length === 0) return 'Nothing'
  return lends.map(describeLend).join('; ')
}

function describeLend(l) {
  if (l.send == null) return l.links?.length ? `${l.type} (following ${l.links.join(', ')})` : l.type
  const kind = { PLACEHOLDER: 'placeholders', MATERIALIZED: 'copies', NONE: 'referenced' }[l.send] ?? l.send
  return `${l.type} (${kind}${l.access ? '' : ', no access'})`
}

const SENDS = { PLACEHOLDER: 'Placeholders', NONE: 'Nothing', MATERIALIZED: 'Copies' }

// A relationship's grants as table rows: per type, what's sent of its items and whether they can be seen. One asked for
// before §11.12 (no send) sent its type as placeholders, seen, and named links to follow.
export function grantRows(lends) {
  if (!lends) return []
  return lends
    .map((l) =>
      l.send == null
        ? { type: l.type, sends: 'Placeholders', sees: true, note: l.links?.length ? `following ${l.links.join(', ')}` : null }
        : { type: l.type, sends: SENDS[l.send] ?? l.send, sees: Boolean(l.access), note: null },
    )
    .sort((a, b) => a.type.localeCompare(b.type))
}

// Each type's state under some grants: PLACEHOLDER, MATERIALIZED (copies), REFERENCED (nothing sent, but seen), or absent (not lent).
function statesOf(lends) {
  const states = {}
  for (const l of lends ?? []) {
    if (l.send == null || l.send === 'PLACEHOLDER') states[l.type] = 'PLACEHOLDER'
    else if (l.send === 'MATERIALIZED') states[l.type] = 'MATERIALIZED'
    else if (l.access) states[l.type] = 'REFERENCED'
  }
  return states
}

const STATE_WORDS = { PLACEHOLDER: 'placeholders', REFERENCED: 'referenced', MATERIALIZED: 'copies' }

// What going from one set of grants to another does, type by type, in words -- from this domain's side: 'outbound' (the
// source, whose items they'd hold or not) or 'inbound' (the target, where proxies are made or removed).
export function describeChanges(from, to, side) {
  const before = statesOf(from)
  const after = statesOf(to)
  const types = [...new Set([...Object.keys(before), ...Object.keys(after)])].sort((a, b) => a.localeCompare(b))
  const here = side === 'inbound'
  return types
    .filter((t) => before[t] !== after[t])
    .map((t) => {
      const was = STATE_WORDS[before[t]] ?? 'not lent'
      const becomes = STATE_WORDS[after[t]] ?? 'not lent'
      const effects = EFFECTS.filter((e) => e.applies(before[t], after[t])).map((e) => (here ? e.here : e.there))
      const detail = effects.length ? ` (${effects.join('; ')})` : ''
      return `${t}: ${was} → ${becomes}${detail}`
    })
}

// What a type going from one state to another does: at the target (here) and, as the source sees it, there.
const EFFECTS = [
  {
    applies: (before) => before === 'PLACEHOLDER',
    here: 'its proxies here, and links to them, are removed',
    there: 'the proxies they hold, and their links to them, are removed',
  },
  { applies: (_, after) => after === 'PLACEHOLDER', here: 'a proxy is made here for each of its items', there: 'a proxy is sent for each of its items' },
  {
    applies: (before) => before === 'MATERIALIZED',
    here: 'the copies held here, and links to them, are removed',
    there: 'the copies they hold, and their links to them, are removed',
  },
  {
    applies: (_, after) => after === 'MATERIALIZED',
    here: 'a copy of each of its items is kept here, and kept up to date',
    there: 'a copy of each of its items is sent, and kept up to date',
  },
  { applies: (before, after) => !after && before, here: 'the type is removed here', there: 'the type is removed there' },
  {
    applies: (before, after) => !before && after === 'REFERENCED',
    here: 'its items can be seen and searched there',
    there: 'they can see and search its items here',
  },
]

const PROPOSAL = {
  outbound: {
    PENDING: { label: 'Change proposed: waiting for their decision', tone: 'waiting' },
    ACCEPTED: { label: 'Change accepted', tone: 'good' },
    DECLINED: { label: 'Change declined by them', tone: 'bad' },
  },
  inbound: {
    PENDING: { label: 'Change proposed: needs your decision', tone: 'waiting' },
    ACCEPTED: { label: 'Change accepted', tone: 'good' },
    DECLINED: { label: 'Change declined', tone: 'bad' },
  },
}

// A relationship's change, if it has one (§11.13): pending, with what it would do; or the last one's outcome, briefly.
function proposalFor(proposal, lends, side) {
  if (!proposal) return null
  const pending = proposal.status === 'PENDING'
  // proposal.by is who proposed it at the source, and who decided at the target.
  const proposer = side === 'outbound' ? proposal.by : null
  const decider = side === 'inbound' ? proposal.by : null
  return {
    ...PROPOSAL[side][proposal.status],
    pending,
    changes: pending ? describeChanges(lends, proposal.lends, side) : [],
    proposed: `${when(proposal.proposedAt)}${by(proposer)}`,
    decided: proposal.decidedAt ? `${when(proposal.decidedAt)}${by(decider)}` : null,
  }
}

// A relationship's grants as the dialog's choice, to edit.
export function choiceFromLends(lends) {
  const choice = {}
  for (const l of lends ?? []) {
    choice[l.type] = l.send == null ? { send: 'PLACEHOLDER', access: true } : { send: l.send, access: Boolean(l.access) }
  }
  return choice
}

// Whether two sets of grants say the same.
export function sameGrants(a, b) {
  const key = (lends) => JSON.stringify(Object.entries(statesOf(lends)).sort(([a], [b]) => a.localeCompare(b)))
  return key(a) === key(b)
}

// What can be sent of a type's items (§11.12). Copies are held only by a domain able to hold them, so they're offered
// only to a peer that hasn't said it can't (holdsCopies false). One that can't refuses them anyway.
export function sendOptions(holdsCopies) {
  return [
    { value: 'NONE', label: 'Nothing' },
    { value: 'PLACEHOLDER', label: 'Placeholders' },
    { value: 'MATERIALIZED', label: 'Copies', disabled: holdsCopies === false },
  ]
}

// What the dialog says of the peer's ability to hold copies, or null when there's nothing to say.
export function copiesNote(name, holdsCopies) {
  return holdsCopies === false ? `${name ?? 'This domain'} can't hold copies of what's lent to it, so it can take placeholders, not copies.` : null
}

// What one type's choice comes to, in words: not lent at all, referenced (nothing sent, but seen), or sent.
// Copies bring what their type is built on (§9.7): "Lent as copies, with Offering and Tagged".
export function describeChoice(send, access, brought) {
  if (send === 'PLACEHOLDER') return access ? 'Lent as placeholders' : 'Placeholders need access'
  if (send === 'MATERIALIZED') {
    const all = brought ? [...brought.supertypes, ...brought.traits] : []
    const withThem = all.length ? `, with ${listOf(all)}` : ''
    return (access ? 'Lent as copies, and seen here too' : 'Lent as copies') + withThem
  }
  return access ? 'Lent as referenced' : 'Not lent'
}

function listOf(names) {
  return names.length < 2 ? names.join('') : `${names.slice(0, -1).join(', ')} and ${names[names.length - 1]}`
}

// The choice of what a new relationship lends, as { [type]: { send, access } } -> the request's lends: each type
// sent as something, or seen.
export function lendsFromChoice(choice) {
  return Object.entries(choice)
    .filter(([, c]) => c.send !== 'NONE' || c.access)
    .map(([type, c]) => ({ type, send: c.send, access: c.access }))
}

// Why a choice can't be asked for, if it can't: a type sent as placeholders, or referenced, that the target couldn't
// see into (the server refuses the same).
// brought: what each type brings as copies (§9.7). A type copies bring along can't also go as placeholders or referenced.
export function lendProblems(choice, brought = {}, holdsCopies = null) {
  const problems = Object.entries(choice)
    .filter(([, c]) => c.send === 'PLACEHOLDER' && !c.access)
    .map(([type]) => `${type} is sent as placeholders, which they could never see into without access.`)
  if (holdsCopies === false) {
    Object.entries(choice).filter(([, c]) => c.send === 'MATERIALIZED')
      .forEach(([type]) => problems.push(`${type} is sent as copies, which they can't hold.`))
  }
  for (const [type, c] of Object.entries(choice)) {
    if (c.send !== 'MATERIALIZED') continue
    for (const supertype of brought[type]?.supertypes ?? []) {
      const other = choice[supertype]
      if (other == null || other.send === 'MATERIALIZED' || (other.send === 'NONE' && !other.access)) continue
      problems.push(`${type} is a kind of ${supertype}, and copies bring what they're a kind of with them, so ${supertype} can't also be lent as `
        + `${other.send === 'PLACEHOLDER' ? 'placeholders' : 'referenced'}. Lend ${supertype} as copies too, or leave it out.`)
    }
  }
  return problems
}

function count(n, one, many) {
  return `${n} ${n === 1 ? one : many}`
}

// What a release removes, in words ("1 proxy, 1 link to it, the type Product and the link type Shelf holds Product").
export function describeRelease(release) {
  const parts = []
  if (release.proxies) parts.push(count(release.proxies, 'item', 'items'))
  const toThem = release.proxies === 1 ? 'it' : 'them'
  if (release.links) parts.push(count(release.links, `link to ${toThem}`, `links to ${toThem}`))
  if (release.types.length) parts.push(`the type${release.types.length === 1 ? '' : 's'} ${release.types.join(', ')}`)
  if (release.linkTypes.length) parts.push(`the link type${release.linkTypes.length === 1 ? '' : 's'} ${release.linkTypes.join('; ')}`)
  if (parts.length === 0) return 'nothing (nothing has been received over it)'
  return parts.length === 1 ? parts[0] : `${parts.slice(0, -1).join(', ')} and ${parts.at(-1)}`
}

export function validateUrl(url) {
  const trimmed = url.trim()
  if (trimmed === '') return null
  try {
    const parsed = new URL(trimmed)
    return parsed.protocol === 'http:' || parsed.protocol === 'https:' ? null : 'An http or https URL.'
  } catch {
    return 'An http or https URL, such as https://warehouse.example.com'
  }
}

// What an admin is asked before a decision that can't be undone. release: for revoke, what it would remove.
export function confirmationFor(decision, relationship, release) {
  switch (decision) {
    case 'accept':
      return (
        `Accept the relationship requested by "${relationship.name}"? Only accept if its admin has told you, by some other ` +
        `means than this screen, that their fingerprint is ${relationship.theirFingerprint} -- anyone can send a request under any name.` +
        (relationship.lends ? ` They'd lend: ${relationship.lends}.` : '') +
        (relationship.ourFingerprint
          ? ` Tell them this domain's fingerprint, ${relationship.ourFingerprint}, so they can check they're really dealing with you.`
          : '')
      )
    case 'reject':
      return `Reject the relationship requested by "${relationship.name}"? It can't be accepted afterwards; they'd have to ask again.`
    case 'accept-change':
      return (
        `Accept the change "${relationship.name}" proposes to what it lends? ` +
        `${relationship.proposal.changes.join('. ')}. Links are removed as ordinary changes, so their history stays.`
      )
    case 'decline-change':
      return `Decline the change "${relationship.name}" proposes? What it lends stays as it is; they can propose again.`
    case 'revoke':
      return (
        `Revoke the relationship with "${relationship.name}"? This is final: nothing more will be received over it, and ` +
        `everything received over it is removed: ${describeRelease(release)}. Links are removed as ordinary changes, so ` +
        `their history stays.`
      )
    default:
      return ''
  }
}

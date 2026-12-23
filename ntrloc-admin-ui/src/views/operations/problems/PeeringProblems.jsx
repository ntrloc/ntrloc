/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
import { Link } from 'react-router-dom'
import { OBSERVED } from '../../peering/PeeringModel'
import { time } from './problemTime'

// Peering's problems (docs/ntrloc-operational-problems-design.md §3.3-§3.5, §3.9): the peer level (nothing can be
// sent to a peer), the type level (a type it refused, held with what depends on it), the item level (items of a type
// refused, grouped), and, on the target, what it refused. Laid out here for what the general view can't do: times in
// the admin's own zone, what was seen or why set apart from what it means, and the items named.


function waiting(count) {
  if (!count) return 'None'
  return count === 1 ? '1 change' : `${count} changes`
}

function ToPeering({ problem }) {
  const { link } = problem.view
  if (!link) return null
  return (
    <Link className="problem-link" to={link.path}>
      {link.label}
    </Link>
  )
}

export function PeerUnreachable({ problem, actions }) {
  const { peer, observed, detail, waiting: count } = problem.fields
  return (
    <>
      <problem-summary>{problem.view.summary}</problem-summary>
      <problem-facts>
        <dt>Since</dt>
        <dd>{time(problem.since)}</dd>
        <dt>Seen</dt>
        <dd>
          {OBSERVED[observed] ?? observed} ({detail})
        </dd>
        <dt>Waiting to go</dt>
        <dd>{waiting(count)}</dd>
        <dt>Address</dt>
        <dd>{peer.url}</dd>
      </problem-facts>
      <problem-detail>{problem.view.detail}</problem-detail>
      <ToPeering problem={problem} />
      {actions}
    </>
  )
}

export function PeerInMaintenance({ problem, actions }) {
  const { until, note, waiting: count } = problem.fields
  return (
    <>
      <problem-summary>{problem.view.summary}</problem-summary>
      <problem-facts>
        <dt>Since</dt>
        <dd>{time(problem.since)}</dd>
        <dt>Back</dt>
        <dd>{until ? time(until) : 'Not said'}</dd>
        {note && (
          <>
            <dt>Its admin says</dt>
            <dd>{note}</dd>
          </>
        )}
        <dt>Waiting to go</dt>
        <dd>{waiting(count)}, once it’s back</dd>
      </problem-facts>
      <ToPeering problem={problem} />
      {actions}
    </>
  )
}

export function PeerNotRecognised({ problem, actions }) {
  return (
    <>
      <problem-summary>{problem.view.summary}</problem-summary>
      <problem-facts>
        <dt>Since</dt>
        <dd>{time(problem.since)}</dd>
        <dt>Waiting to go</dt>
        <dd>{waiting(problem.fields.waiting)}</dd>
      </problem-facts>
      <problem-detail>{problem.view.detail}</problem-detail>
      <ToPeering problem={problem} />
      {actions}
    </>
  )
}

// What the target said, by reason (§3.6): who can act on it is in the detail.
const REASON = {
  UNKNOWN_MESSAGE: 'Needs a newer version there',
  CANT_HOLD_COPIES: 'Can’t hold copies',
  NAME_TAKEN: 'Its own type has that name',
  CONTENT_MISMATCH: 'What arrived didn’t match',
  NOT_VALID: 'Not valid there',
  FAILED: 'Keeps failing there',
}

function Reason({ refusal }) {
  return (
    <>
      <dt>Why</dt>
      <dd>
        {REASON[refusal.reason] ?? refusal.reason}: {refusal.text}
      </dd>
    </>
  )
}

export function TypeHeld({ problem, actions }) {
  const { refusal, waiting: count } = problem.fields
  return (
    <>
      <problem-summary>{problem.view.summary}</problem-summary>
      <problem-facts>
        <dt>Since</dt>
        <dd>{time(problem.since)}</dd>
        <Reason refusal={refusal} />
        <dt>Waiting to go</dt>
        <dd>{waiting(count)}</dd>
      </problem-facts>
      <problem-detail>{problem.view.detail}</problem-detail>
      <ToPeering problem={problem} />
      {actions}
    </>
  )
}

export function ItemsFailing({ problem, actions }) {
  const { refusal, items, first } = problem.fields
  const more = items - first.length
  return (
    <>
      <problem-summary>{problem.view.summary}</problem-summary>
      <problem-facts>
        <dt>Since</dt>
        <dd>{time(problem.since)}</dd>
        <Reason refusal={refusal} />
        {first.length > 0 && (
          <>
            <dt>{items === 1 ? 'Item' : 'Items'}</dt>
            <dd>
              {first.map((item) => item.label).join(', ')}
              {more > 0 ? ` and ${more} more` : ''}
            </dd>
          </>
        )}
      </problem-facts>
      <problem-detail>{problem.view.detail}</problem-detail>
      <ToPeering problem={problem} />
      {actions}
    </>
  )
}

// On the target: refused from a source. No actions: it can't resend, but its admin may be the one to fix the cause.
export function Refused({ problem }) {
  const { refusal } = problem.fields
  return (
    <>
      <problem-summary>{problem.view.summary}</problem-summary>
      <problem-facts>
        <dt>Since</dt>
        <dd>{time(problem.since)}</dd>
        <Reason refusal={refusal} />
      </problem-facts>
      <problem-detail>{problem.view.detail}</problem-detail>
      <ToPeering problem={problem} />
    </>
  )
}

/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
import { useEffect, useState } from 'react'
import { onBackgroundWorkChanged, onSchemaChanged } from '../../../global/delegate/ClusterEventDelegate'
import './ItemTypeTransitionsView.css'

async function fetchTransitions(itemTypeId) {
  const res = await fetch(`/api/admin/schema/item-types/${itemTypeId}/transitions`, { credentials: 'same-origin' })
  if (res.status === 404) return null
  if (!res.ok) throw new Error(`Failed to load the transitions (${res.status})`)
  return res.json()
}

function counted(n, unit) {
  const [one, many] = unit === 'LINKS' ? ['link', 'links'] : ['item', 'items']
  return `${n.toLocaleString()} ${n === 1 ? one : many}`
}

function days(since) {
  const n = Math.max(0, Math.floor((Date.now() - Date.parse(since)) / 86_400_000))
  if (n === 0) return 'today'
  return `${n} ${n === 1 ? 'day' : 'days'} ago`
}

const HEADING = {
  REQUIRED_ON_CREATE: 'Required on create → required',
  DEPRECATED: 'Deprecated → removed',
  MINIMUM_ON_CREATE: 'Minimum for new items → for every item',
  MAXIMUM_GOING_FORWARD: 'Maximum for new links → for every item',
}

const STANDING = {
  REQUIRED_ON_CREATE: 'still lack it',
  DEPRECATED: 'still hold it',
  MINIMUM_ON_CREATE: 'still have too few links',
  MAXIMUM_GOING_FORWARD: 'still have too many links',
}

const READY = {
  REQUIRED_ON_CREATE: 'Every one has it: it can be made required.',
  DEPRECATED: 'None holds it any more: it can be removed.',
  MINIMUM_ON_CREATE: 'Every item has enough links: the minimum can apply to every item.',
  MAXIMUM_GOING_FORWARD: 'No item has too many links: the maximum can apply to every item.',
}

function standing(t) {
  return `${t.remaining.toLocaleString()} of ${counted(t.of, t.unit)} ${STANDING[t.kind]}`
}

// The change since the oldest daily count shown (the trend keeps up to 90 days), once there's one before today.
function trend(t) {
  const today = new Date().toISOString().slice(0, 10)
  const first = t.trend[0]
  if (!first || first.day >= today) return null
  const change = t.remaining - first.remaining
  if (change === 0) return `no change since ${first.day}`
  return `${change < 0 ? '' : '+'}${change.toLocaleString()} since ${first.day}`
}

// The item type's open transitions (docs/ntrloc-schema-evolution-plan.md steps 3.4, 4.5): for each property set required
// on create or deprecated, and each perspective whose minimum or maximum applies going forward, how many of this type's
// items -- or, for a link's property, of those links -- still stand in the way, since when, and the trend from the
// daily counts. Read again when the schema changes or background work moves on.
function ItemTypeTransitionsView({ itemTypeId }) {
  const [transitions, setTransitions] = useState(undefined)

  useEffect(() => {
    let current = true
    const load = () => {
      fetchTransitions(itemTypeId)
        .then((loaded) => current && setTransitions(loaded))
        .catch(() => current && setTransitions(false))
    }
    load()
    const unsubscribeSchema = onSchemaChanged(load)
    const unsubscribeWork = onBackgroundWorkChanged(load)
    return () => {
      current = false
      unsubscribeSchema()
      unsubscribeWork()
    }
  }, [itemTypeId])

  if (transitions === undefined) return <p className="item-type-transitions-hint">Loading…</p>
  if (transitions === false) return <p className="item-type-transitions-hint">The transitions couldn&apos;t be loaded.</p>
  if (transitions === null) return <p className="item-type-transitions-hint">Not in live yet.</p>
  if (transitions.length === 0) {
    return (
      <p className="item-type-transitions-hint">
        No open transitions. Making a property required on create or deprecating it, or setting a link&apos;s limits for new
        items only, opens one.
      </p>
    )
  }

  return (
    <item-type-transitions data-testid="item-type-transitions">
      {transitions.map((t) => (
        <item-type-transition key={t.transitionId} data-subject={t.subject}>
          <item-type-transition-title>
            <strong>{t.through ? `${t.through}: ${t.subject}` : t.subject}</strong>
            <span className="item-type-transition-kind">{HEADING[t.kind]}</span>
            {t.readyToClose && <span className="item-type-transition-badge item-type-transition-ready">Ready to close</span>}
            {t.stalled && <span className="item-type-transition-badge item-type-transition-stalled">Stalled</span>}
          </item-type-transition-title>
          <item-type-transition-detail>
            {standing(t)}
            {trend(t) && ` · ${trend(t)}`} · opened {days(t.openedAt)}
          </item-type-transition-detail>
          {t.readyToClose && (
            <item-type-transition-detail>{READY[t.kind]}</item-type-transition-detail>
          )}
        </item-type-transition>
      ))}
    </item-type-transitions>
  )
}

export default ItemTypeTransitionsView

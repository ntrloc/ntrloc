/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
import { useEffect, useState } from 'react'
import { onBackgroundWorkChanged, onSchemaChanged } from '../../../global/delegate/ClusterEventDelegate'
import './ItemTypeRevisionsView.css'

async function fetchRevisions(itemTypeId) {
  const res = await fetch(`/api/admin/schema/item-types/${itemTypeId}/revisions`, { credentials: 'same-origin' })
  if (res.status === 404) return null
  if (!res.ok) throw new Error(`Failed to load the revisions (${res.status})`)
  return res.json()
}

function items(n) {
  return `${n.toLocaleString()} ${n === 1 ? 'item' : 'items'}`
}

function links(n) {
  return `${n.toLocaleString()} ${n === 1 ? 'link' : 'links'}`
}

// A cardinality revision's limits, with any that apply going forward marked.
function limits(r) {
  let range = `${r.min}-${r.max}`
  if (r.max == null) range = `${r.min}-any`
  else if (r.min === r.max) range = `${r.max}`
  const notes = [r.minOnCreate && 'minimum for new items only', r.maxGoingForward && 'maximum for new links only'].filter(Boolean)
  return notes.length ? `${range} (${notes.join('; ')})` : range
}

function LatestMark({ revision, latest }) {
  return revision === latest ? <span className="item-type-revisions-latest"> (latest)</span> : null
}

// A structural revision no item or link is at any more (step 5.3): nothing only it defines is offered to consumers.
function RetiredMark({ revision, inUse }) {
  return inUse && !inUse.includes(revision) ? <span className="item-type-revisions-latest"> (retired)</span> : null
}

// Deprecated properties some item or link still holds a value for (step 5.3).
function StillHeld({ names, unit }) {
  if (!names?.length) return null
  return (
    <p className="item-type-revisions-hint">
      Deprecated, still held by some {unit}: {names.join(', ')}.
    </p>
  )
}

// One perspective's link-count revisions (step 4.6): how many of this type's items are at each.
function PerspectiveRevisions({ perspective }) {
  return (
    <section className="item-type-revisions-section" data-perspective={perspective.perspective}>
      <h4>{perspective.perspective}: how many links</h4>
      <p className="item-type-revisions-hint">
        {perspective.itemsBehind === 0
          ? 'Every item is at the latest revision.'
          : `${items(perspective.itemsBehind)} behind the latest. Each moves up once its links meet a later one.`}
        {perspective.itemsNotJudged > 0 && ` ${items(perspective.itemsNotJudged)} not judged yet.`}
      </p>
      <table>
        <thead>
          <tr>
            <th>Revision</th>
            <th>Limits</th>
            <th>Items</th>
          </tr>
        </thead>
        <tbody>
          {perspective.revisions.map((r) => (
            <tr key={r.revision}>
              <td>
                {r.revision}
                <LatestMark revision={r.revision} latest={perspective.latest} />
              </td>
              <td>{limits(r)}</td>
              <td>{r.items.toLocaleString()}</td>
            </tr>
          ))}
        </tbody>
      </table>
    </section>
  )
}

// One link type's structural revisions (its properties, step 4.6): how many links are at each.
function LinkTypeRevisions({ linkType }) {
  return (
    <section className="item-type-revisions-section" data-link-type={linkType.perspective}>
      <h4>{linkType.perspective}: link properties</h4>
      <p className="item-type-revisions-hint">
        {linkType.linksBehind === 0
          ? 'Every link is at the latest revision.'
          : `${links(linkType.linksBehind)} behind the latest. Each moves up once its values meet a later one.`}
      </p>
      <StillHeld names={linkType.deprecatedHeld} unit="links" />
      <table>
        <thead>
          <tr>
            <th>Revision</th>
            <th>Links</th>
          </tr>
        </thead>
        <tbody>
          {linkType.revisions.map((r) => (
            <tr key={r.revision}>
              <td>
                {r.revision}
                <LatestMark revision={r.revision} latest={linkType.latest} />
                <RetiredMark revision={r.revision} inUse={linkType.inUse} />
              </td>
              <td>{r.items.toLocaleString()}</td>
            </tr>
          ))}
        </tbody>
      </table>
    </section>
  )
}

// The item type's revisions in live, newest first, with how many items are at each (docs/ntrloc-schema-evolution-plan.md
// steps 2.5, 4.6): its structure's, then for each of its links how many links its items have, and the link's
// properties (counting links). Read again when the schema changes or a promotion moves on.
function ItemTypeRevisionsView({ itemTypeId }) {
  const [revisions, setRevisions] = useState(undefined)

  useEffect(() => {
    let current = true
    const load = () => {
      fetchRevisions(itemTypeId)
        .then((loaded) => current && setRevisions(loaded))
        .catch(() => current && setRevisions(false))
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

  if (revisions === undefined) return <p className="item-type-revisions-hint">Loading…</p>
  if (revisions === false) return <p className="item-type-revisions-hint">The revisions couldn&apos;t be loaded.</p>
  if (revisions === null) return <p className="item-type-revisions-hint">Not in live yet.</p>

  return (
    <item-type-revisions data-testid="item-type-revisions">
      <p className="item-type-revisions-hint">
        {revisions.itemsBehind === 0
          ? 'Every item is at the latest revision.'
          : `${items(revisions.itemsBehind)} behind the latest revision. Each moves up once its values meet a later one.`}
      </p>
      <StillHeld names={revisions.deprecatedHeld} unit="items" />
      <table>
        <thead>
          <tr>
            <th>Revision</th>
            <th>Items</th>
          </tr>
        </thead>
        <tbody>
          {revisions.revisions.map((r) => (
            <tr key={r.revision}>
              <td>
                {r.revision}
                <LatestMark revision={r.revision} latest={revisions.latest} />
                <RetiredMark revision={r.revision} inUse={revisions.inUse} />
              </td>
              <td>{r.items.toLocaleString()}</td>
            </tr>
          ))}
        </tbody>
      </table>
      {(revisions.perspectives ?? []).map((p) => (
        <PerspectiveRevisions key={p.perspectiveId} perspective={p} />
      ))}
      {(revisions.linkTypes ?? []).map((l) => (
        <LinkTypeRevisions key={l.linkTypeId} linkType={l} />
      ))}
    </item-type-revisions>
  )
}

export default ItemTypeRevisionsView

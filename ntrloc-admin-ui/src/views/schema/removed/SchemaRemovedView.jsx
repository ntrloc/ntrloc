/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
import { KIND_LABELS, useRemovals } from '../../../global/model/RemovalModel'
import './SchemaRemovedView.css'

/** Everything removed from the schema and not restored since, newest first: each removal by the element removed. */
function SchemaRemovedView({ selectedRemovalId, onSelectRemoval }) {
  const { status, removals } = useRemovals()
  if (status === 'error') return <p>Couldn't load what's been removed.</p>
  if (status !== 'ready') return <p>Loading…</p>
  if (removals.length === 0) return <p>Nothing removed.</p>
  return (
    <ul className="schema-removed-list">
      {removals.map((removal) => (
        <li key={removal.removalId}>
          <button
            type="button"
            className="schema-removed-list-item"
            aria-current={removal.removalId === selectedRemovalId || undefined}
            onClick={() => onSelectRemoval(removal.removalId)}
          >
            <span className="schema-removed-name">{removal.element.name}</span>
            <span className="schema-removed-kind">
              {KIND_LABELS[removal.element.kind]}
              {removal.element.parent && ` · ${removal.element.parent}`}
            </span>
          </button>
        </li>
      ))}
    </ul>
  )
}

export default SchemaRemovedView

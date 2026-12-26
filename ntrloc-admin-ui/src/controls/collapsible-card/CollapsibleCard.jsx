/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
import ModifiedDot from '../modified-dot/ModifiedDot'
import './CollapsibleCard.css'

/** Also used by other collapsible boxes that should read the same as a card, e.g. a link's. */
export function TriangleIcon({ expanded }) {
  return (
    <svg aria-hidden="true" className="collapsible-card-icon" viewBox="0 0 12 10" width="12" height="10" fill="currentColor">
      {expanded ? <polygon points="6 0 12 10 0 10" /> : <polygon points="0 0 12 0 6 10" />}
    </svg>
  )
}

/**
 * A card that collapses to its title bar, each on its own, so several can be open. Controlled. actions sit outside the
 * toggle; mark ('modified' or 'reconcile') shows it holds a change in the current draft.
 */
function CollapsibleCard({ title, expanded, onToggle, actions, mark, children }) {
  return (
    <collapsible-card data-expanded={expanded || undefined}>
      <collapsible-card-header>
        <button type="button" className="collapsible-card-toggle" aria-expanded={expanded} onClick={onToggle}>
          <TriangleIcon expanded={expanded} />
          <span className="collapsible-card-title">{title}</span>
          {mark && <ModifiedDot kind={mark} />}
        </button>
        {actions && <collapsible-card-actions>{actions}</collapsible-card-actions>}
      </collapsible-card-header>
      {expanded && <collapsible-card-body>{children}</collapsible-card-body>}
    </collapsible-card>
  )
}

export default CollapsibleCard

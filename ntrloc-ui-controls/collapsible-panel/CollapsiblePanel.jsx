/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
import './CollapsiblePanel.css'

function ChevronIcon({ direction }) {
  return (
    <svg
      aria-hidden="true"
      viewBox="0 0 24 24"
      width="16"
      height="16"
      fill="none"
      stroke="currentColor"
      strokeWidth="2"
      strokeLinecap="round"
      strokeLinejoin="round"
    >
      {direction === 'left' ? <polyline points="15 18 9 12 15 6" /> : <polyline points="9 18 15 12 9 6" />}
    </svg>
  )
}

/**
 * A panel that's locked open, collapsed to a rail, or floating over the content while the rail is hovered
 * (useCollapsiblePanel). Controlled. side: 'left' (default) or 'right'. title is optional.
 */
function CollapsiblePanel({ title, side = 'left', locked, collapsed, floating, onToggleLocked, onMouseEnter, onMouseLeave, children, ...rest }) {
  // Points the way the panel would move: towards its edge to collapse, away from it to open.
  const away = side === 'left' ? 'right' : 'left'
  return (
    <collapsible-panel
      data-collapsed={collapsed || undefined}
      data-floating={floating || undefined}
      data-side={side}
      onMouseEnter={onMouseEnter}
      onMouseLeave={onMouseLeave}
      {...rest}
    >
      <collapsible-panel-content>
        <collapsible-panel-header>
          {title && <span className="collapsible-panel-title">{title}</span>}
          <button
            type="button"
            className="collapsible-panel-toggle"
            onClick={onToggleLocked}
            title={locked ? 'Collapse' : 'Lock open'}
            aria-label={locked ? 'Collapse' : 'Lock open'}
          >
            <ChevronIcon direction={locked ? side : away} />
          </button>
        </collapsible-panel-header>
        {children}
      </collapsible-panel-content>
    </collapsible-panel>
  )
}

export default CollapsiblePanel

/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
import './PaneView.css'

/**
 * A search-view pane: a header (title, minimize or maximize, close) over its children. maximized is SearchViewModel's,
 * as the layout needs it.
 */
function PaneView({ title, onClose, maximized = false, onToggleMaximize, children }) {
  return (
    <pane-view data-maximized={maximized || undefined}>
      <pane-view-header>
        <span className="pane-view-title">{title}</span>
        <div className="pane-view-header-controls">
          <button type="button" className="pane-view-control-btn" title="Minimize">
            −
          </button>
          <button
            type="button"
            className="pane-view-control-btn"
            title={maximized ? 'Restore' : 'Maximize'}
            onClick={onToggleMaximize}
          >
            {maximized ? '🗗' : '⛶'}
          </button>
          <button type="button" className="pane-view-control-btn" title="Close" onClick={onClose}>
            ✕
          </button>
        </div>
      </pane-view-header>
      {children}
    </pane-view>
  )
}

export default PaneView

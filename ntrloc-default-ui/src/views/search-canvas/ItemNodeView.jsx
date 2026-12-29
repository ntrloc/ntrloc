/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
import { useEffect, useState } from 'react'
import { fetchItem } from '../../global/api'
import DisplayMenuView from './DisplayMenuView'
import ResultTileView from './ResultTileView'
import { defaultDisplay, displayOptions } from './displayChoice'
import { dragNode } from './dragNode'
import { useReportedSize } from './useReportedSize'

function ExpandIcon({ expanded }) {
  // Expand: one box branching out to two; collapse: two gathered back into one.
  return (
    <svg width="13" height="11" viewBox="0 0 13 11" fill="none" stroke="currentColor" strokeWidth="1.2" aria-hidden="true">
      {expanded ? (
        <>
          <rect x="0.6" y="0.6" width="3.4" height="3.4" />
          <rect x="0.6" y="7" width="3.4" height="3.4" />
          <rect x="9" y="3.8" width="3.4" height="3.4" />
          <path d="M4 2.3h2.5v6.4H4M6.5 5.5H9" />
        </>
      ) : (
        <>
          <rect x="0.6" y="3.8" width="3.4" height="3.4" />
          <rect x="9" y="0.6" width="3.4" height="3.4" />
          <rect x="9" y="7" width="3.4" height="3.4" />
          <path d="M4 5.5h2.5M9 2.3H6.5v6.4H9" />
        </>
      )}
    </svg>
  )
}

/** The display with no links nested: an expanded item's links are on the canvas instead. */
function withoutLinks(display) {
  return { ...display, links: Object.fromEntries(Object.entries(display.links).map(([name, chosen]) => [name, { ...chosen, shown: false }])) }
}

/**
 * One item pulled out of a search onto the canvas, with its own Display menu from then on. A result keeps the tile it had
 * and the way the search showed it; a linked item, which came without links of its own, loads in full and starts from
 * its type's default display. A snapshot of the item as it was when pulled out. Expanded, its linked items are nodes of
 * their own, joined to it by lines; collapsed, they're back as nested tiles.
 */
function ItemNodeView({ node, schema, selected, onMove, onFocus, onClose, onPullOut, onExpand, onCollapse, onSize }) {
  const type = schema?.items.find((t) => t.name === node.item.itemType)
  const [display, setDisplay] = useState(() => node.display ?? defaultDisplay(displayOptions(schema, type)))
  const [item, setItem] = useState(node.load ? null : node.item)
  const [error, setError] = useState(null)
  useEffect(() => {
    if (!node.load) return
    fetchItem(node.item.itemType, node.item.itemId).then(setItem, (e) => setError(e.message))
  }, [node.load, node.item.itemType, node.item.itemId])

  const ref = useReportedSize(onSize)

  const expandable = item && Object.entries(item.links ?? {}).some(([name, list]) => display.links[name]?.shown && list.length > 0)

  return (
    <item-node ref={ref} style={{ left: node.x, top: node.y, zIndex: node.z }} onPointerDown={onFocus} data-selected={selected ? '' : undefined}>
      <canvas-node-header onPointerDown={(e) => dragNode(e, onFocus, onMove)}>
        <span>{node.item.displayLabel}</span>
        <canvas-node-buttons>
          <button
            type="button"
            onClick={() => (node.expanded ? onCollapse() : onExpand(item, display))}
            disabled={!node.expanded && !expandable}
            aria-label={node.expanded ? 'Collapse linked items' : 'Expand linked items'}
            title={node.expanded ? 'Collapse linked items' : 'Expand linked items'}
          >
            <ExpandIcon expanded={node.expanded} />
          </button>
          <button type="button" onClick={onClose} aria-label="Close item" title="Close">
            ✕
          </button>
        </canvas-node-buttons>
      </canvas-node-header>
      <item-node-body>
        <search-node-toolbar>
          <DisplayMenuView options={displayOptions(schema, type)} display={display} onChange={setDisplay} />
        </search-node-toolbar>
        {item ? (
          <ResultTileView
            item={item}
            display={node.expanded ? withoutLinks(display) : display}
            onPullOut={(pulled, linked) => onPullOut(pulled, linked ? null : display)}
          />
        ) : (
          <p className="search-node-none">{error ?? 'Loading…'}</p>
        )}
      </item-node-body>
    </item-node>
  )
}

export default ItemNodeView

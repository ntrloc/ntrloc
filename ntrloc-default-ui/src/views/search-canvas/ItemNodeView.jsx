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

/**
 * One item pulled out of a search onto the canvas, with its own Display menu from then on. A result keeps the tile it had
 * and the way the search showed it; a linked item, which came without links of its own, loads in full and starts from
 * its type's default display. A snapshot of the item as it was when pulled out.
 */
function ItemNodeView({ node, schema, selected, onMove, onFocus, onClose, onPullOut }) {
  const type = schema?.items.find((t) => t.name === node.item.itemType)
  const [display, setDisplay] = useState(() => node.display ?? defaultDisplay(displayOptions(schema, type)))
  const [item, setItem] = useState(node.load ? null : node.item)
  const [error, setError] = useState(null)
  useEffect(() => {
    if (!node.load) return
    fetchItem(node.item.itemType, node.item.itemId).then(setItem, (e) => setError(e.message))
  }, [node.load, node.item.itemType, node.item.itemId])

  return (
    <item-node style={{ left: node.x, top: node.y }} onPointerDown={onFocus} data-selected={selected ? '' : undefined}>
      <canvas-node-header onPointerDown={(e) => dragNode(e, onFocus, onMove)}>
        <span>{node.item.displayLabel}</span>
        <canvas-node-buttons>
          <button type="button" onClick={onClose} aria-label="Close item" title="Close">
            ✕
          </button>
        </canvas-node-buttons>
      </canvas-node-header>
      <item-node-body>
        <search-node-toolbar>
          <DisplayMenuView options={displayOptions(schema, type)} display={display} onChange={setDisplay} />
        </search-node-toolbar>
        {item ? <ResultTileView item={item} display={display} onPullOut={(pulled, linked) => onPullOut(pulled, linked ? null : display)} /> : <p className="search-node-none">{error ?? 'Loading…'}</p>}
      </item-node-body>
    </item-node>
  )
}

export default ItemNodeView

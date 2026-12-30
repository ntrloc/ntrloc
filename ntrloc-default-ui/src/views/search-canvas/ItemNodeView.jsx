/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
import { useEffect, useState } from 'react'
import { fetchItem } from '../../global/api'
import IconButton from '@ntrloc/ui-controls/icon-button/IconButton'
import DisplayMenuView from './DisplayMenuView'
import { ItemDetails } from './ResultTileView'
import { typeColor } from './typeColor'
import { defaultDisplay, displayOptions } from './displayChoice'
import { dragNode } from './dragNode'
import { startResize } from './tileLayout'
import { useReportedSize } from './useReportedSize'

const MIN_SIZE = { width: 220, height: 120 }

/** The display with no links nested: an expanded item's links are on the canvas instead. */
function withoutLinks(display) {
  return { ...display, links: Object.fromEntries(Object.entries(display.links).map(([name, chosen]) => [name, { ...chosen, shown: false }])) }
}

/**
 * One item pulled out of a search onto the canvas: its type as the title bar, its label beside its own Display menu,
 * then what it shows. A result starts the way the search showed it; a linked item, which came without links of its
 * own, loads in full and starts from its type's default display. A snapshot of the item as it was when pulled out.
 * Expanded, its linked items are nodes of their own, joined to it by lines; collapsed, they're back as nested tiles. It
 * sizes to what it shows until resized by its grip; then what doesn't fit scrolls.
 */
function ItemNodeView({ node, schema, zoom, selected, onMove, onFocus, onClose, onPullOut, onExpand, onCollapse, onSize }) {
  const type = schema?.items.find((t) => t.name === node.item.itemType)
  const [display, setDisplay] = useState(() => node.display ?? defaultDisplay(displayOptions(schema, type)))
  const [item, setItem] = useState(node.load ? null : node.item)
  const [error, setError] = useState(null)
  useEffect(() => {
    if (!node.load) return
    fetchItem(node.item.itemType, node.item.itemId).then(setItem, (e) => setError(e.message))
  }, [node.load, node.item.itemType, node.item.itemId])

  const ref = useReportedSize(onSize)
  const [size, setSize] = useState(null)

  const expandable = item && Object.entries(item.links ?? {}).some(([name, list]) => display.links[name]?.shown && list.length > 0)

  return (
    <item-node
      ref={ref}
      style={{ left: node.x, top: node.y, zIndex: node.z, ...size }}
      onPointerDown={onFocus}
      data-selected={selected ? '' : undefined}
      data-sized={size ? '' : undefined}
    >
      <canvas-node-header data-item-type="" style={{ background: typeColor(node.item.itemType) }} onPointerDown={(e) => dragNode(e, onFocus, onMove)}>
        <span>{node.item.itemType}</span>
        <canvas-node-buttons>
          <IconButton
            icon={node.expanded ? 'collapse' : 'expand'}
            label={node.expanded ? 'Collapse linked items' : 'Expand linked items'}
            onClick={() => (node.expanded ? onCollapse() : onExpand(item, display))}
            disabled={!node.expanded && !expandable}
          />
          <IconButton icon="x" label="Close item" onClick={onClose} />
        </canvas-node-buttons>
      </canvas-node-header>
      <item-node-body>
        <item-node-label-row>
          <item-node-label>{(item ?? node.item).displayLabel}</item-node-label>
          <DisplayMenuView options={displayOptions(schema, type)} display={display} onChange={setDisplay} />
        </item-node-label-row>
        {item ? (
          <ItemDetails item={item} display={node.expanded ? withoutLinks(display) : display} pullOutLinked={(linked) => onPullOut(linked, null)} />
        ) : (
          <p className="search-node-none">{error ?? 'Loading…'}</p>
        )}
      </item-node-body>
      <search-node-grip
        onPointerDown={(e) => {
          onFocus()
          startResize(e, size ?? { width: ref.current.offsetWidth, height: ref.current.offsetHeight }, zoom, setSize, MIN_SIZE)
        }}
        aria-label="Resize item"
      />
    </item-node>
  )
}

export default ItemNodeView

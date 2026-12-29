/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
import { useEffect, useLayoutEffect, useRef, useState } from 'react'
import { fetchItem } from '../../global/api'
import { DisplayMenu, LinkChoices, LinkTree } from './DisplayMenuView'
import { LinkedTile } from './ResultTileView'
import { defaultDisplay, displayOptions } from './displayChoice'
import { dragNode } from './dragNode'
import { startResize, useUniformColumns } from './tileLayout'
import { useReportedSize } from './useReportedSize'

/** How many columns a group opens with at most, and how tall it can open before it scrolls. */
const OPENING_COLUMNS = 3
const OPENING_MAX_HEIGHT = 480
const GRID_GAP = 8
const BODY_PADDING = 16

/**
 * The items an expanded item reaches through one link, as a single node: one line from the item instead of one per
 * linked item, each tile still one link (its own properties on it, as when nested). Moves as a group. Its own Display
 * menu chooses what the tiles show, starting from what the expanded item showed of that link, and can add the linked
 * items' own links: the first time one is chosen, the group's items load in full (they came one hop deep, without
 * links of their own). Its tiles sit in uniform columns like a search's results, scrolling (once selected) within a
 * size set by its corner grip; it opens wide enough for a few columns, as tall as they need up to a limit.
 */
function GroupNodeView({ node, schema, zoom, selected, onMove, onFocus, onClose, onPullOut, onSize }) {
  const ref = useReportedSize(onSize)
  const targetType = schema?.items.find((t) => t.name === node.links[0].item.itemType)
  const targetLinks = displayOptions(schema, targetType).links
  const [chosen, setChosen] = useState(() => ({
    ...node.chosen,
    links: Object.fromEntries(Object.entries(defaultDisplay(displayOptions(schema, targetType)).links).map(([name, c]) => [name, { ...c, shown: false }])),
  }))
  const [full, setFull] = useState(null)
  const wantsLinks = Object.values(chosen.links).some((c) => c.shown)
  useEffect(() => {
    if (!wantsLinks || full) return
    Promise.all(node.links.map((link) => fetchItem(link.item.itemType, link.item.itemId))).then(
      (items) => setFull(Object.fromEntries(items.map((item) => [item.itemId, item]))),
      () => setFull({}),
    )
  }, [wantsLinks, full, node.links])

  const { gridRef, gridStyle, columnWidth } = useUniformColumns(zoom, [chosen, full])
  // Null until the first measurement; height stays open (capped) until the grip sets one.
  const [size, setSize] = useState(null)
  useLayoutEffect(() => {
    if (size || !columnWidth) return
    const columns = Math.min(OPENING_COLUMNS, node.links.length)
    setSize({ width: columns * columnWidth + (columns - 1) * GRID_GAP + BODY_PADDING, height: null })
  }, [size, columnWidth, node.links.length])
  const bodyRef = useRef(null)
  const bodyStyle = size ? { width: size.width, height: size.height ?? undefined, maxHeight: size.height ? undefined : OPENING_MAX_HEIGHT } : undefined

  return (
    <group-node ref={ref} style={{ left: node.x, top: node.y, zIndex: node.z }} onPointerDown={onFocus} data-selected={selected ? '' : undefined}>
      <canvas-node-header onPointerDown={(e) => dragNode(e, onFocus, onMove)}>
        <span>
          {node.linkName} · {node.links.length}
        </span>
        <canvas-node-buttons>
          <button type="button" onClick={onClose} aria-label="Close group" title="Close">
            ✕
          </button>
        </canvas-node-buttons>
      </canvas-node-header>
      <search-node-toolbar className="group-node-toolbar">
        <DisplayMenu>
          <LinkChoices option={node.option} chosen={chosen} onChange={(change) => setChosen((c) => ({ ...c, ...change }))} />
          <LinkTree options={targetLinks} links={chosen.links} onChange={(links) => setChosen((c) => ({ ...c, links }))} />
        </DisplayMenu>
        {wantsLinks && !full && <span className="group-node-loading">Loading links…</span>}
      </search-node-toolbar>
      <group-node-body ref={bodyRef} style={bodyStyle}>
        <search-node-scroll>
          <search-node-grid ref={gridRef} style={gridStyle}>
            {node.links.map((link) => (
              <LinkedTile
                key={link.linkId}
                link={link}
                chosen={chosen}
                full={full?.[link.item.itemId]}
                onPullOut={() => onPullOut(link.item, null)}
                pullOutLinked={(item) => onPullOut(item, null)}
              />
            ))}
          </search-node-grid>
        </search-node-scroll>
      </group-node-body>
      <search-node-grip
        onPointerDown={(e) => {
          onFocus()
          startResize(e, { width: bodyRef.current.offsetWidth, height: bodyRef.current.offsetHeight }, zoom, setSize, { width: 180, height: 120 })
        }}
        aria-label="Resize group"
      />
    </group-node>
  )
}

export default GroupNodeView

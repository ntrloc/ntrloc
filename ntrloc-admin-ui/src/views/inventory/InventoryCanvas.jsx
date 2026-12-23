/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
import { useEffect, useLayoutEffect, useRef, useState } from 'react'
import { startDiagramDrag } from '../../controls/diagram/startDiagramDrag'
import { ITEM_DRAG_TYPE } from '../search/searchpane/SearchResultItemView'

// An item dragged from a search result may be dropped here.
function handleDragOver(event) {
  if (!event.dataTransfer.types.includes(ITEM_DRAG_TYPE)) return
  event.preventDefault()
  event.dataTransfer.dropEffect = 'copy'
}

// Where items dropped from the search results sit, one node each, with lines for the links drawn
// between them; and the binaries reached from them, as nodes of their own, with their binary links (`binaryLinks`) as
// dashed lines. A node can be dragged to move it; clicking (not dragging) a node or a line selects it,
// clicking the background clears the selection. Hovering a node shows a menu beside it: dragging an item's
// link handle onto another item asks to link the two (onLinkNodes(fromId, toId)); hovering its expand
// handle lists the node's links (perspectivesOf(node)), and clicking one brings in what it
// links to (onExpand(node, perspective)).
//
// The canvas pans and zooms like the other diagram editors: drag the background or scroll to pan,
// ctrl/cmd + scroll (or pinch) to zoom around the pointer. `toolbar` floats over the top of the
// canvas and stays put; `banner` sits under it; `footer` floats at the bottom.
function InventoryCanvas({
  nodes,
  links,
  binaryLinks,
  selection,
  onDropItem,
  onMoveNode,
  onImageError,
  onSelect,
  onLinkNodes,
  perspectivesOf,
  onExpand,
  toolbar,
  banner,
  footer,
}) {
  const ref = useRef(null)
  const nodeElements = useRef(new Map())
  const [sizes, setSizes] = useState({})
  // The link being dragged out: the node it starts from, and where the pointer is.
  const [linking, setLinking] = useState(null)
  // The canvas point at the top left of the surface, and screen pixels per canvas unit.
  const [view, setView] = useState({ x: 0, y: 0, zoom: 1 })

  // Scrolling pans; ctrl/cmd + scroll (a trackpad pinch arrives as that too) zooms around the
  // pointer. A listener of its own, since React's wheel handler can't stop the page scrolling.
  useEffect(() => {
    const el = ref.current
    function handleWheel(event) {
      event.preventDefault()
      setView((current) => {
        if (!(event.ctrlKey || event.metaKey)) {
          return { ...current, x: current.x + event.deltaX / current.zoom, y: current.y + event.deltaY / current.zoom }
        }
        const box = el.getBoundingClientRect()
        const offsetX = event.clientX - box.left
        const offsetY = event.clientY - box.top
        const zoom = Math.min(MAX_ZOOM, Math.max(MIN_ZOOM, current.zoom * Math.exp(-event.deltaY * 0.002)))
        return {
          x: current.x + offsetX / current.zoom - offsetX / zoom,
          y: current.y + offsetY / current.zoom - offsetY / zoom,
          zoom,
        }
      })
    }
    el.addEventListener('wheel', handleWheel, { passive: false })
    return () => el.removeEventListener('wheel', handleWheel)
  }, [])

  // Each node's drawn size, for where the lines meet it -- measured after every render, kept only
  // when something changed.
  useLayoutEffect(() => {
    const measured = {}
    for (const [id, el] of nodeElements.current) measured[id] = { w: el.offsetWidth, h: el.offsetHeight }
    setSizes((current) => (JSON.stringify(current) === JSON.stringify(measured) ? current : measured))
  })

  // Where the pointer is, in canvas units.
  function canvasPoint(event) {
    const box = ref.current.getBoundingClientRect()
    return { x: view.x + (event.clientX - box.left) / view.zoom, y: view.y + (event.clientY - box.top) / view.zoom }
  }

  // Dragging the background pans; a click on it clears the selection.
  function handleBackgroundPointerDown(event) {
    if (event.target !== ref.current) return
    const start = view
    startDiagramDrag(
      event,
      start.zoom,
      (dx, dy) => setView({ ...start, x: start.x - dx, y: start.y - dy }),
      (moved) => moved || onSelect(null),
      { threshold: 3 },
    )
  }

  function center(node) {
    const size = sizes[node.id] ?? { w: 0, h: 0 }
    return { x: node.x + size.w / 2, y: node.y + size.h / 2 }
  }

  function handleDrop(event) {
    const data = event.dataTransfer.getData(ITEM_DRAG_TYPE)
    if (!data) return
    event.preventDefault()
    const { x, y } = canvasPoint(event)
    onDropItem(JSON.parse(data), x - NODE_GRAB_X, y - NODE_GRAB_Y)
  }

  function handleNodePointerDown(event, node) {
    startDiagramDrag(
      event,
      view.zoom,
      (dx, dy) => onMoveNode(node.id, node.x + dx, node.y + dy),
      // Only a click selects; a drag just moves it.
      (moved) => moved || onSelect('node', node.id),
      { threshold: 3 },
    )
  }

  // Drags a line out from the node to the pointer; let go over another node to link the two.
  function handleLinkHandlePointerDown(event, node) {
    if (event.button !== 0) return
    event.preventDefault()
    event.stopPropagation()
    setLinking({ from: node.id, ...canvasPoint(event) })

    function move(e) {
      setLinking((current) => current && { ...current, ...canvasPoint(e) })
    }
    function end(e) {
      window.removeEventListener('pointermove', move)
      window.removeEventListener('pointerup', end)
      window.removeEventListener('pointercancel', end)
      setLinking(null)
      const target = document.elementFromPoint(e.clientX, e.clientY)?.closest('[data-node-id]')
      const to = target?.dataset.nodeId
      if (to && to !== node.id) onLinkNodes(node.id, to)
    }
    window.addEventListener('pointermove', move)
    window.addEventListener('pointerup', end)
    window.addEventListener('pointercancel', end)
  }

  const byId = new Map(nodes.map((n) => [n.id, n]))

  // A line between two nodes on the canvas, labelled with what its from end calls it; clicking it selects it as `kind`.
  function line(link, kind, attributes) {
    const from = byId.get(link.from)
    const to = byId.get(link.to)
    if (!from || !to) return null
    const a = center(from)
    const b = center(to)
    return (
      <g
        key={link.id}
        className="inventory-link"
        data-selected={(selection?.kind === kind && selection.id === link.id) || undefined}
        {...attributes}
        onPointerDown={(event) => {
          event.stopPropagation()
          onSelect(kind, link.id)
        }}
      >
        <line className="inventory-link-hit" x1={a.x} y1={a.y} x2={b.x} y2={b.y} />
        <line className="inventory-link-line" x1={a.x} y1={a.y} x2={b.x} y2={b.y} />
        <text className="inventory-link-label" x={(a.x + b.x) / 2} y={(a.y + b.y) / 2 - 6}>
          {link.fromName}
        </text>
      </g>
    )
  }
  const linkingFrom = linking && byId.get(linking.from)

  return (
    <inventory-canvas data-linking={linking ? true : undefined}>
      <inventory-canvas-toolbar>{toolbar}</inventory-canvas-toolbar>
      {banner}
      {footer}
      <inventory-canvas-surface
        ref={ref}
        onDragOver={handleDragOver}
        onDrop={handleDrop}
        onPointerDown={handleBackgroundPointerDown}
      >
        {nodes.length === 0 && <p className="inventory-canvas-hint">Drag items here from the search results.</p>}
        <inventory-canvas-world style={{ transform: `scale(${view.zoom}) translate(${-view.x}px, ${-view.y}px)` }}>
          <svg className="inventory-links" aria-hidden="true">
            {links.map((link) =>
              line(link, 'link', { 'data-pending': !link.saved || link.changed || undefined, 'data-link-id': link.id }),
            )}
            {binaryLinks.map((link) =>
              line(link, 'binaryLink', { 'data-binary-link-id': link.id, 'data-binary': true }),
            )}
            {linkingFrom && (
              <line
                className="inventory-link-drag"
                x1={center(linkingFrom).x}
                y1={center(linkingFrom).y}
                x2={linking.x}
                y2={linking.y}
              />
            )}
          </svg>
          {nodes.map((node) => (
            <div
              key={node.id}
              ref={(el) => {
                if (el) nodeElements.current.set(node.id, el)
                else nodeElements.current.delete(node.id)
              }}
              className="inventory-node"
              data-node-id={node.id}
              data-kind={node.kind ?? 'item'}
              data-selected={(selection?.kind === 'node' && selection.id === node.id) || undefined}
              data-new={node.isNew || undefined}
              style={{ left: node.x, top: node.y }}
              onPointerDown={(event) => handleNodePointerDown(event, node)}
            >
              {node.image && (
                <img
                  className="inventory-node-image"
                  src={node.image}
                  alt=""
                  loading="lazy"
                  draggable={false}
                  onError={() => onImageError(node.id, node.image)}
                />
              )}
              <span className="inventory-node-label">{node.displayLabel}</span>
              <span className="inventory-node-type">
                {node.kind === 'binary' ? (node.binary.mimeType ?? 'binary') : node.itemType}
              </span>
              <div className="inventory-node-menu">
                {node.kind !== 'binary' && (
                  <button
                    type="button"
                    className="inventory-node-menu-btn"
                    title="Drag onto another item to link them"
                    aria-label={`Link ${node.displayLabel}`}
                    onPointerDown={(event) => handleLinkHandlePointerDown(event, node)}
                  >
                    <svg
                      viewBox="0 0 24 24"
                      width="16"
                      height="16"
                      fill="none"
                      stroke="currentColor"
                      strokeWidth="2"
                      strokeLinecap="round"
                      strokeLinejoin="round"
                      aria-hidden="true"
                    >
                      <path d="M10 13a5 5 0 0 0 7.54.54l3-3a5 5 0 0 0-7.07-7.07l-1.72 1.71" />
                      <path d="M14 11a5 5 0 0 0-7.54-.54l-3 3a5 5 0 0 0 7.07 7.07l1.71-1.71" />
                    </svg>
                  </button>
                )}
                {!node.isNew && (
                  <div className="inventory-node-expand">
                    <button
                      type="button"
                      className="inventory-node-menu-btn"
                      title="Show what's linked"
                      aria-label={`Show what's linked to ${node.displayLabel}`}
                      onPointerDown={(event) => event.stopPropagation()}
                    >
                      <svg
                        viewBox="0 0 24 24"
                        width="16"
                        height="16"
                        fill="none"
                        stroke="currentColor"
                        strokeWidth="2"
                        strokeLinecap="round"
                        strokeLinejoin="round"
                        aria-hidden="true"
                      >
                        <circle cx="6" cy="12" r="2.5" />
                        <circle cx="18" cy="5" r="2.5" />
                        <circle cx="18" cy="19" r="2.5" />
                        <path d="M8.2 10.8 15.8 6.2M8.2 13.2l7.6 4.6" />
                      </svg>
                    </button>
                    <ul className="inventory-node-flyout" role="menu">
                      {perspectivesOf(node).length === 0 && <li className="inventory-node-flyout-empty">No links</li>}
                      {perspectivesOf(node).map((p) => (
                        <li key={p.id} role="none">
                          <button
                            type="button"
                            role="menuitem"
                            onPointerDown={(event) => event.stopPropagation()}
                            onClick={() => onExpand(node, p)}
                          >
                            {p.name} <span className="inventory-node-flyout-target">{p.target?.name}</span>
                          </button>
                        </li>
                      ))}
                    </ul>
                  </div>
                )}
              </div>
            </div>
          ))}
        </inventory-canvas-world>
      </inventory-canvas-surface>
    </inventory-canvas>
  )
}

// Where in a node the pointer holds it when dropped: near its top left, so it lands under the pointer.
const NODE_GRAB_X = 20
const NODE_GRAB_Y = 14

const MIN_ZOOM = 0.3
const MAX_ZOOM = 3

export default InventoryCanvas

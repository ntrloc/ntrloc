/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
import { useEffect, useRef, useState } from 'react'
import { fetchProjectionSchema } from '../../global/api'
import ItemNodeView from './ItemNodeView'
import SearchNodeView from './SearchNodeView'
import './SearchCanvasView.css'

const MIN_ZOOM = 0.3
const MAX_ZOOM = 2

let nextId = 1

/**
 * An infinite canvas of searches, each a node holding its criteria and, once run, its results. Scrolling pans,
 * Ctrl/Cmd+scroll zooms, dragging the background pans; a node moves by its title bar. Clicking a node selects it, and
 * over the selected node the wheel scrolls its results instead; clicking the background deselects it. A maximized search
 * covers the viewport: the canvas holds still and the wheel scrolls its results, until it's restored.
 */
function SearchCanvasView() {
  const [schema, setSchema] = useState(null)
  const [error, setError] = useState(null)
  const [nodes, setNodes] = useState([])
  const [view, setView] = useState({ x: 0, y: 0, zoom: 1 })
  const [selectedId, setSelectedId] = useState(null)
  const [maximizedId, setMaximizedId] = useState(null)
  const [surfaceSize, setSurfaceSize] = useState({ width: 0, height: 0 })
  const canvasRef = useRef(null)
  const viewRef = useRef(view)
  viewRef.current = view
  const maximizedRef = useRef(maximizedId)
  maximizedRef.current = maximizedId
  // The result being dragged out of a search, and how that search showed it.
  const pulling = useRef(null)

  useEffect(() => {
    fetchProjectionSchema().then(setSchema, (e) => setError(e.message))
  }, [])

  useEffect(() => {
    const el = canvasRef.current
    if (!el) return
    const observer = new ResizeObserver(([entry]) => setSurfaceSize({ width: entry.contentRect.width, height: entry.contentRect.height }))
    observer.observe(el)
    return () => observer.disconnect()
  }, [])

  useEffect(() => {
    const el = canvasRef.current
    if (!el) return
    function onWheel(event) {
      if (event.target.closest('criterion-counts, display-menu-panel')) return
      // Maximized, the canvas holds still: the wheel only ever scrolls the search's results.
      if (maximizedRef.current !== null) {
        event.preventDefault()
        el.querySelector('search-node[data-maximized] search-node-scroll')?.scrollBy(event.deltaX, event.deltaY)
        return
      }
      const zooming = event.ctrlKey || event.metaKey
      // Dropdowns scroll natively (above); over the selected search, the wheel scrolls its results.
      const node = event.target.closest('search-node[data-selected]')
      if (node && !zooming) {
        const results = node.querySelector('search-node-scroll')
        if (results) {
          event.preventDefault()
          results.scrollBy(event.deltaX, event.deltaY)
          return
        }
      }
      event.preventDefault()
      const current = viewRef.current
      if (zooming) {
        const rect = el.getBoundingClientRect()
        const px = event.clientX - rect.left
        const py = event.clientY - rect.top
        const zoom = Math.min(MAX_ZOOM, Math.max(MIN_ZOOM, current.zoom * Math.exp(-event.deltaY * 0.002)))
        setView({ x: current.x + px / current.zoom - px / zoom, y: current.y + py / current.zoom - py / zoom, zoom })
      } else {
        setView({ ...current, x: current.x + event.deltaX / current.zoom, y: current.y + event.deltaY / current.zoom })
      }
    }
    el.addEventListener('wheel', onWheel, { passive: false })
    return () => el.removeEventListener('wheel', onWheel)
  }, [])

  function startPan(event) {
    if (event.button !== 0 || event.target !== event.currentTarget || maximizedRef.current !== null) return
    setSelectedId(null)
    const start = { x: event.clientX, y: event.clientY, view: viewRef.current }
    const move = (e) =>
      setView({ ...start.view, x: start.view.x - (e.clientX - start.x) / start.view.zoom, y: start.view.y - (e.clientY - start.y) / start.view.zoom })
    const up = () => {
      window.removeEventListener('pointermove', move)
      window.removeEventListener('pointerup', up)
    }
    window.addEventListener('pointermove', move)
    window.addEventListener('pointerup', up)
  }

  function addSearch() {
    const el = canvasRef.current
    const offset = (nodes.length % 6) * 30
    const x = view.x + (el ? 40 / view.zoom : 0) + offset
    const y = view.y + (el ? 40 / view.zoom : 0) + offset
    const id = nextId++
    setNodes((all) => [...all, { id, kind: 'search', x, y }])
    setSelectedId(id)
  }

  function pullOut(item, display) {
    pulling.current = { item, display }
  }

  function dragOver(event) {
    if (!pulling.current || event.target.closest('search-node, item-node')) return
    event.preventDefault()
    event.dataTransfer.dropEffect = 'copy'
  }

  /** A result dropped on empty canvas becomes an item node where it was let go. */
  function drop(event) {
    const pulled = pulling.current
    pulling.current = null
    if (!pulled || event.target.closest('search-node, item-node')) return
    event.preventDefault()
    const rect = canvasRef.current.getBoundingClientRect()
    const current = viewRef.current
    const id = nextId++
    const x = current.x + (event.clientX - rect.left) / current.zoom
    const y = current.y + (event.clientY - rect.top) / current.zoom
    // Without a display it's a linked item: it loads in full, links and all.
    setNodes((all) => [...all, { id, kind: 'item', x, y, item: pulled.item, display: pulled.display, load: !pulled.display }])
    setSelectedId(id)
  }

  function moveNode(id, dx, dy) {
    setNodes((all) => all.map((n) => (n.id === id ? { ...n, x: n.x + dx / viewRef.current.zoom, y: n.y + dy / viewRef.current.zoom } : n)))
  }

  function bringToFront(id) {
    setNodes((all) => {
      const node = all.find((n) => n.id === id)
      return node && all[all.length - 1] !== node ? [...all.filter((n) => n.id !== id), node] : all
    })
  }

  return (
    <search-canvas-view>
      <search-canvas-toolbar>
        <button type="button" className="search-canvas-new" onClick={addSearch} disabled={!schema}>
          + New search
        </button>
        {error && <span className="search-canvas-error">{error}</span>}
        <span className="search-canvas-hint">Scroll to pan (over the selected search: to scroll its results) · Ctrl/⌘+scroll to zoom · drag the background to pan · drag a result out onto the canvas to keep it · maximize a search to give it the whole view</span>
      </search-canvas-toolbar>
      <search-canvas-surface
        ref={canvasRef}
        onPointerDown={startPan}
        onDragOver={dragOver}
        onDrop={drop}
        onDragEnd={() => (pulling.current = null)}
      >
        <search-canvas-world style={{ transform: `scale(${view.zoom}) translate(${-view.x}px, ${-view.y}px)` }}>
          {nodes.map((node) => {
            const common = {
              node,
              schema,
              selected: node.id === selectedId,
              onMove: (dx, dy) => moveNode(node.id, dx, dy),
              onFocus: () => {
                bringToFront(node.id)
                setSelectedId(node.id)
              },
              onClose: () => {
                setNodes((all) => all.filter((n) => n.id !== node.id))
                if (maximizedId === node.id) setMaximizedId(null)
              },
            }
            const maximized = node.id === maximizedId
            return node.kind === 'item' ? (
              <ItemNodeView key={node.id} {...common} onPullOut={pullOut} />
            ) : (
              <SearchNodeView
                key={node.id}
                {...common}
                zoom={maximized ? 1 : view.zoom}
                viewport={{ ...view, ...surfaceSize }}
                maximized={maximized}
                onToggleMaximize={() => {
                  if (!maximized) common.onFocus()
                  setMaximizedId(maximized ? null : node.id)
                }}
                onPullOut={pullOut}
              />
            )
          })}
        </search-canvas-world>
        {nodes.length === 0 && schema && <p className="search-canvas-empty">Start with + New search.</p>}
      </search-canvas-surface>
    </search-canvas-view>
  )
}

export default SearchCanvasView

/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
import Button from '@ntrloc/ui-controls/button/Button'
import { useEffect, useLayoutEffect, useRef, useState } from 'react'
import { fetchCreateSchema, fetchItem, fetchProjectionSchema } from '../../global/api'
import { refOf, requirementsByItem, waysByItem } from './changeRequest'
import DraftNodeView from './DraftNodeView'
import GroupNodeView from './GroupNodeView'
import ItemNodeView from './ItemNodeView'
import { displayOptions } from './displayChoice'
import LinkLinesView from './LinkLinesView'
import PendingLinksView from './PendingLinksView'
import SearchNodeView from './SearchNodeView'
import { usePendingChange } from './usePendingChange'
import './SearchCanvasView.css'

const MIN_ZOOM = 0.3
const MAX_ZOOM = 2

let nextId = 1
let nextFileKey = 1
// Each node brought to the front, or added, goes above all the others.
let topZ = 1

/** How far right of an item its broken-out linked items go, and the space between them in their column. */
const EXPAND_GAP = 280
const STACK_GAP = 24

/**
 * An infinite canvas of searches, each a node holding its criteria and, once run, its results. Scrolling pans,
 * Ctrl/Cmd+scroll zooms, dragging the background pans; a node moves by its title bar. Clicking a node selects it, and
 * over the selected node the wheel scrolls its results instead; clicking the background deselects it. A maximized search
 * covers the viewport: the canvas holds still and the wheel scrolls its results, until it's restored. Items are edited
 * where they're shown, new ones are made as draft nodes, and links are made between any of them; all of it is the
 * pending change, marked where it is and saved (or discarded) together from one quiet summary.
 */
function SearchCanvasView() {
  const [schema, setSchema] = useState(null)
  // What the user may create: drafts' types, the properties they may fill and their binary links.
  const [createSchema, setCreateSchema] = useState(null)
  const [error, setError] = useState(null)
  const [nodes, setNodes] = useState([])
  // Lines between broken-out items, one per link: {id: linkId, from, to, name, reverse, owner}, and for a link (not a
  // group's line) values (its properties), shown (those the display picked), ownerType (`from`'s type) and ends (the two
  // items' ids).
  const [lines, setLines] = useState([])
  // Item nodes' sizes, for where their lines meet them.
  const [sizes, setSizes] = useState({})
  const nodesRef = useRef(nodes)
  nodesRef.current = nodes
  const linesRef = useRef(lines)
  linesRef.current = lines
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
  const change = usePendingChange(schema, nodes, setNodes, sizes, setLines)
  // Where the pointer is, in canvas units, while a link is being made: where its arrow points.
  const [pointer, setPointer] = useState(null)

  useEffect(() => {
    fetchProjectionSchema().then(setSchema, (e) => setError(e.message))
    fetchCreateSchema().then(setCreateSchema, (e) => setError(e.message))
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
      // Dropdowns scroll natively (above); over the selected search, the wheel scrolls its results, and over a selected
      // item resized too small for what it shows, what it shows.
      const node = event.target.closest('search-node[data-selected], group-node[data-selected], item-node[data-selected]')
      if (node && !zooming) {
        const results = node.querySelector('search-node-scroll, item-node-body')
        if (results && results.scrollHeight + results.scrollWidth > results.clientHeight + results.clientWidth) {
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

  /**
   * A new search, or a new item (a draft, part of the pending change), near the view's top-left, each a little further
   * down and right than the last.
   */
  function addNode(kind) {
    const el = canvasRef.current
    const offset = (nodes.length % 6) * 30
    const x = view.x + (el ? 40 / view.zoom : 0) + offset
    const y = view.y + (el ? 40 / view.zoom : 0) + offset
    const id = nextId++
    const node = kind === 'draft' ? { id, kind, x, y, z: ++topZ, typeName: '', values: {} } : { id, kind, x, y, z: ++topZ }
    setNodes((all) => [...all, node])
    setSelectedId(id)
  }

  /** A pointer position in canvas units. */
  function canvasPoint(event) {
    const rect = canvasRef.current.getBoundingClientRect()
    const current = viewRef.current
    return { x: current.x + (event.clientX - rect.left) / current.zoom, y: current.y + (event.clientY - rect.top) / current.zoom }
  }

  /** While a link is being made, a press anywhere finishes it on a lit node, or stops it. */
  function pressWhileLinking(event) {
    if (!change.linking) return
    event.stopPropagation()
    event.preventDefault()
    change.finishLink(Number(event.target.closest('[data-tile-id]')?.dataset.tileId))
  }

  const linkStateOf = (node) => {
    if (!change.linking || node.id === change.linking.from) return undefined
    return change.linking.targets.has(node.id) ? 'target' : 'dim'
  }

  function chooseDraftType(id, typeName) {
    setNodes((all) => all.map((n) => (n.id === id ? { ...n, typeName, values: {}, binaries: {} } : n)))
    change.forget(new Set([id]), nodes)
  }

  function addDraftFiles(id, name, files) {
    const added = files.map((file) => ({ key: `f${nextFileKey++}`, file, url: URL.createObjectURL(file) }))
    setNodes((all) => all.map((n) => (n.id === id ? { ...n, binaries: { ...n.binaries, [name]: [...(n.binaries?.[name] ?? []), ...added] } } : n)))
  }

  function removeDraftFile(id, name, key) {
    setNodes((all) =>
      all.map((n) => {
        if (n.id !== id) return n
        n.binaries[name].filter((f) => f.key === key).forEach((f) => URL.revokeObjectURL(f.url))
        return { ...n, binaries: { ...n.binaries, [name]: n.binaries[name].filter((f) => f.key !== key) } }
      }),
    )
  }

  function pullOut(item, display) {
    pulling.current = { item, display }
  }

  function dragOver(event) {
    if (!pulling.current || event.target.closest('search-node, item-node, group-node, draft-node')) return
    event.preventDefault()
    event.dataTransfer.dropEffect = 'copy'
  }

  /** A result dropped on empty canvas becomes an item node where it was let go. */
  function drop(event) {
    const pulled = pulling.current
    pulling.current = null
    if (!pulled || event.target.closest('search-node, item-node, group-node, draft-node')) return
    event.preventDefault()
    const rect = canvasRef.current.getBoundingClientRect()
    const current = viewRef.current
    const id = nextId++
    const x = current.x + (event.clientX - rect.left) / current.zoom
    const y = current.y + (event.clientY - rect.top) / current.zoom
    // Without a display it's a linked item: it loads in full, links and all.
    setNodes((all) => [...all, { id, kind: 'item', x, y, z: ++topZ, item: pulled.item, display: pulled.display, load: !pulled.display }])
    setSelectedId(id)
  }

  /**
   * Breaks an item's shown links out onto the canvas, one link at a time. Its linked items not yet on the canvas go
   * together as one group behind one line, or as a plain item node when there's only one; one already there as an item
   * node is joined to, not repeated, and a link already drawn isn't drawn again. New nodes stack to the item's right.
   */
  function expand(parentId, item, display) {
    const all = nodesRef.current
    const parent = all.find((n) => n.id === parentId)
    const type = schema.items.find((t) => t.name === item.itemType)
    const linkOptions = displayOptions(schema, type).links
    const onCanvas = new Map(all.filter((n) => n.kind === 'item').map((n) => [n.item.itemId, n.id]))
    const drawn = new Set(linesRef.current.map((l) => l.id))
    const added = []
    const newLines = []
    const x = parent.x + (sizes[parentId]?.width ?? 300) + EXPAND_GAP
    // Stacked under the one before once sizes are known (below), until moved by hand.
    const place = (node) => added.push({ ...node, x, y: parent.y, z: ++topZ, parentId, stack: added.length })
    for (const [name, list] of Object.entries(item.links ?? {})) {
      const chosen = display.links[name]
      if (!chosen?.shown) continue
      const reverse = type?.links?.[name]?.reverse ?? ''
      const line = (link, to, withProperties) =>
        newLines.push({
          id: link ? link.linkId : `group:${to}`,
          from: parentId,
          to,
          name,
          reverse,
          values: link?.properties ?? {},
          shown: withProperties ? [...chosen.linkProperties] : [],
          ownerType: item.itemType,
          ends: link ? [item.itemId, link.item.itemId] : null,
          owner: parentId,
        })
      const undrawn = list.filter((link) => !drawn.has(link.linkId))
      const fresh = undrawn.filter((link) => !onCanvas.has(link.item.itemId))
      undrawn.filter((link) => onCanvas.has(link.item.itemId)).forEach((link) => line(link, onCanvas.get(link.item.itemId), true))
      if (fresh.length === 1) {
        const id = nextId++
        onCanvas.set(fresh[0].item.itemId, id)
        place({ id, kind: 'item', item: fresh[0].item, display: null, load: true })
        line(fresh[0], id, true)
      } else if (fresh.length > 1) {
        // Each tile in a group is one link, carrying its own properties, so the group's line carries none.
        const id = nextId++
        place({ id, kind: 'group', linkName: name, links: fresh, chosen, option: linkOptions.find((o) => o.name === name) })
        line(null, id, false)
      }
      undrawn.forEach((link) => drawn.add(link.linkId))
    }
    setNodes([...all.map((n) => (n.id === parentId ? { ...n, expanded: true } : n)), ...added])
    setLines([...linesRef.current, ...newLines])
  }

  /** What an item broke out: the nodes its expansion added, and what they in turn broke out. */
  function brokenOut(all, parentId) {
    const found = new Set()
    const gather = (id) =>
      all.filter((n) => n.parentId === id).forEach((n) => {
        found.add(n.id)
        gather(n.id)
      })
    gather(parentId)
    return found
  }

  /** Gathers back what an item broke out, and the lines it drew. */
  function collapse(parentId) {
    const all = nodesRef.current
    const removed = brokenOut(all, parentId)
    setNodes(all.filter((n) => !removed.has(n.id)).map((n) => (n.id === parentId ? { ...n, expanded: false } : n)))
    setLines(linesRef.current.filter((l) => l.owner !== parentId && !removed.has(l.from) && !removed.has(l.to)))
    if (removed.has(selectedId)) setSelectedId(parentId)
  }

  /** Removes a node, with whatever it broke out, and every line that met any of them. */
  function close(id) {
    const all = nodesRef.current
    const removed = brokenOut(all, id).add(id)
    const remaining = all.filter((n) => !removed.has(n.id))
    setNodes(remaining)
    change.forget(removed, remaining)
    setLines(linesRef.current.filter((l) => !removed.has(l.from) && !removed.has(l.to)))
    if (removed.has(maximizedId)) setMaximizedId(null)
    if (removed.has(selectedId)) setSelectedId(null)
  }

  // Broken-out items stack in a column by their real heights, each under the one before, as their sizes come in.
  useLayoutEffect(() => {
    let changed = false
    const next = nodes.map((n) => {
      if (n.stack === undefined || n.stack === 0) return n
      const above = nodes.find((m) => m.parentId === n.parentId && m.stack === n.stack - 1)
      const height = above && sizes[above.id]?.height
      if (!height) return n
      const y = above.y + height + STACK_GAP
      if (y === n.y) return n
      changed = true
      return { ...n, y }
    })
    if (changed) setNodes(next)
  }, [nodes, sizes])

  // Items being fetched to be brought out, so an answer that comes again meanwhile doesn't bring one out twice.
  const bringing = useRef(new Set())

  /**
   * Whatever the pending change leaves short of something (a cover a delete would leave without its product, say), and
   * has no node of its own, is brought out beside an item on the canvas it's linked to, with that link's line, so it can
   * show what it needs and offer the ways out. One brought out and left alone (not moved, changed, linked or deleted) goes
   * again once nothing's needed of it: when the delete that called for it is undone, say.
   */
  useEffect(() => {
    if (!schema) return
    const requirements = change.validation?.requirements ?? []
    const needed = new Set(requirements.map((r) => r.subject.item))
    const all = nodesRef.current
    const touched = (n) =>
      n.expanded ||
      change.edits[n.item.itemId] ||
      change.deletes[n.item.itemId] ||
      change.links.some((l) => l.from === n.id || l.to === n.id) ||
      Object.values(change.linkChanges).some((c) => c.ends.includes(n.item.itemId))
    const brought = all.filter((n) => n.kind === 'item' && n.brought)
    const kept = new Set(brought.filter(touched).map((n) => n.id))
    const going = new Set(brought.filter((n) => !kept.has(n.id) && !needed.has(n.item.itemId)).map((n) => n.id))
    if (kept.size || going.size) {
      setNodes((current) => current.filter((n) => !going.has(n.id)).map((n) => (kept.has(n.id) ? { ...n, brought: false } : n)))
      setLines((current) => current.filter((l) => !going.has(l.from) && !going.has(l.to)))
    }
    const shown = new Set(all.filter((n) => n.kind === 'item').map((n) => n.item.itemId))
    for (const { subject } of requirements) {
      const { item: itemId, itemType } = subject
      if (!itemId || itemId.startsWith('$') || shown.has(itemId) || bringing.current.has(itemId)) continue
      bringing.current.add(itemId)
      fetchItem(itemType, itemId)
        .then((full) => bringOut(full))
        .catch(() => {})
        .finally(() => bringing.current.delete(itemId))
    }
    // Only a new answer from the server calls for this.
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [change.validation, schema])

  /** An item (loaded in full) brought out beside the first item on the canvas it's linked to, joined to it by that link. */
  function bringOut(full) {
    const all = nodesRef.current
    const byItem = new Map(all.filter((n) => n.kind === 'item').map((n) => [n.item.itemId, n]))
    if (byItem.has(full.itemId)) return
    const found = Object.entries(full.links ?? {})
      .flatMap(([name, list]) => list.map((link) => ({ name, link })))
      .find(({ link }) => byItem.has(link.item.itemId))
    if (!found) return
    const anchor = byItem.get(found.link.item.itemId)
    const id = nextId++
    const beside = all.filter((n) => n.broughtBeside === anchor.id).length
    const x = anchor.x + (sizes[anchor.id]?.width ?? 300) + EXPAND_GAP
    const y = anchor.y + beside * 260
    setNodes((current) => [...current, { id, kind: 'item', x, y, z: ++topZ, item: full, display: null, brought: true, broughtBeside: anchor.id }])
    setLines((current) => [
      ...current,
      {
        id: found.link.linkId,
        from: id,
        to: anchor.id,
        name: found.name,
        reverse: schema.items.find((t) => t.name === full.itemType)?.links?.[found.name]?.reverse ?? '',
        values: found.link.properties ?? {},
        shown: [],
        ownerType: full.itemType,
        ends: [full.itemId, anchor.item.itemId],
        owner: id,
      },
    ])
  }

  function moveNode(id, dx, dy) {
    // A node moved by hand leaves its stack, and so does everything stacked under it.
    setNodes((all) => {
      const moved = all.find((n) => n.id === id)
      const leaving = (n) => n.id === id || (moved?.stack !== undefined && n.parentId === moved.parentId && n.stack > moved.stack)
      return all.map((n) => {
        if (n.id === id) return { ...n, x: n.x + dx / viewRef.current.zoom, y: n.y + dy / viewRef.current.zoom, stack: undefined, brought: false }
        return leaving(n) ? { ...n, stack: undefined } : n
      })
    })
  }

  /**
   * Raises a node above the others by its stacking order, never by moving its element: moving it would take focus from
   * a field inside it and lose a click in progress.
   */
  function bringToFront(id) {
    setNodes((all) => {
      const node = all.find((n) => n.id === id)
      if (!node || node.z === topZ) return all
      const z = ++topZ
      return all.map((n) => (n.id === id ? { ...n, z } : n))
    })
  }

  const boxes = Object.fromEntries(nodes.filter((n) => sizes[n.id]).map((n) => [n.id, { x: n.x, y: n.y, ...sizes[n.id] }]))
  const reasons = requirementsByItem(change.validation)
  const ways = waysByItem(change.validation)
  // What the change needs of items with no node to show it on (one a delete leaves short of a link it needs, say).
  const onCanvas = new Set(nodes.flatMap((n) => (n.kind === 'draft' ? ['$' + refOf(n)] : n.kind === 'item' ? [n.item.itemId] : [])))
  const elsewhere = [...new Set(Object.entries(reasons).filter(([item]) => !onCanvas.has(item)).flatMap(([, byWhat]) => Object.values(byWhat).flat()))]
  const types = createSchema?.items ?? []

  return (
    <search-canvas-view>
      <search-canvas-toolbar>
        <Button icon="plus" className="search-canvas-new" onClick={() => addNode('search')} disabled={!schema}>
          New search
        </Button>
        <Button variant="secondary" icon="plus" onClick={() => addNode('draft')} disabled={!schema || !createSchema}>
          New item
        </Button>
        {error && <span className="search-canvas-error">{error}</span>}
        {change.linking ? (
          <span className="search-canvas-linking">Click a lit item to link it as {change.linking.name} · Escape to cancel</span>
        ) : (
          <span className="search-canvas-hint">Scroll to pan (over the selected search: to scroll its results) · Ctrl/⌘+scroll to zoom · drag the background to pan · drag a result out onto the canvas to keep it · ✎ on an item edits it · maximize a search to give it the whole view</span>
        )}
        {change.pending && (
          <change-summary>
            {elsewhere.map((reason) => (
              <span key={reason} className="change-reason">
                {reason}
              </span>
            ))}
            {change.problems.map((p) => (
              <span key={`${p.path}:${p.message}`} className="change-reason">
                {p.message}
              </span>
            ))}
            <span>{change.count === 1 ? '1 change' : `${change.count} changes`}</span>
            <Button onClick={change.save} disabled={!change.ready}>
              {change.busy ? 'Saving…' : 'Save'}
            </Button>
            <Button variant="ghost-secondary" onClick={change.discard} disabled={change.busy}>
              Discard
            </Button>
          </change-summary>
        )}
      </search-canvas-toolbar>
      <search-canvas-surface
        ref={canvasRef}
        onPointerDown={startPan}
        onPointerDownCapture={pressWhileLinking}
        onPointerMove={(e) => change.linking && setPointer(canvasPoint(e))}
        data-linking={change.linking ? '' : undefined}
        onDragOver={dragOver}
        onDrop={drop}
        onDragEnd={() => (pulling.current = null)}
      >
        <search-canvas-world style={{ transform: `scale(${view.zoom}) translate(${-view.x}px, ${-view.y}px)` }}>
          <LinkLinesView
            lines={lines}
            boxes={boxes}
            schema={schema}
            editing={new Set(nodes.filter((n) => n.editing).map((n) => n.id))}
            changes={change.linkChanges}
            gone={new Set(nodes.filter((n) => n.kind === 'item' && change.deletes[n.item.itemId]).map((n) => n.id))}
            onEdit={change.editLink}
            onRemove={change.removeExistingLink}
            onRestore={change.restoreLink}
          />
          {schema && (
            <PendingLinksView
              schema={schema}
              tiles={nodes}
              links={change.links}
              boxes={boxes}
              linking={change.linking}
              pointer={pointer}
              onValue={change.setLinkValue}
              onRemove={change.removeLink}
            />
          )}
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
              onClose: () => close(node.id),
            }
            const maximized = node.id === maximizedId
            if (node.kind === 'draft')
              return (
                <DraftNodeView
                  key={node.id}
                  {...common}
                  types={types}
                  reasons={reasons['$' + refOf(node)]}
                  linkState={linkStateOf(node)}
                  onRemove={() => close(node.id)}
                  onChooseType={(typeName) => chooseDraftType(node.id, typeName)}
                  onValue={(name, value) => setNodes((all) => all.map((n) => (n.id === node.id ? { ...n, values: { ...n.values, [name]: value } } : n)))}
                  onStartLink={(name) => change.startLink(node, name)}
                  onAddFiles={(name, files) => addDraftFiles(node.id, name, files)}
                  onRemoveFile={(name, key) => removeDraftFile(node.id, name, key)}
                  onSize={(size) => setSizes((all) => ({ ...all, [node.id]: size }))}
                />
              )
            if (node.kind === 'group')
              return (
                <GroupNodeView
                  key={node.id}
                  {...common}
                  zoom={view.zoom}
                  onPullOut={pullOut}
                  onSize={(size) => setSizes((all) => ({ ...all, [node.id]: size }))}
                />
              )
            return node.kind === 'item' ? (
              <ItemNodeView
                key={node.id}
                {...common}
                zoom={view.zoom}
                pending={change.edits[node.item.itemId]}
                linkState={linkStateOf(node)}
                onEdit={(name, value, original) => change.edit(node.item, name, value, original)}
                onStartLink={(name, linkedIds) => change.startLink(node, name, linkedIds)}
                reasons={reasons[node.item.itemId]}
                ways={ways[node.item.itemId]}
                linkChanges={change.linkChanges}
                deletes={change.deletes}
                onDelete={() => change.deleteItem(node.item)}
                onKeep={() => change.keepItem(node.item.itemId)}
                onToggleEdit={() => setNodes((all) => all.map((n) => (n.id === node.id ? { ...n, editing: !n.editing } : n)))}
                onEditLink={change.editLink}
                onRemoveLink={change.removeExistingLink}
                onRestoreLink={change.restoreLink}
                onPullOut={pullOut}
                onExpand={(item, display) => expand(node.id, item, display)}
                onCollapse={() => collapse(node.id)}
                onSize={(size) => setSizes((all) => ({ ...all, [node.id]: size }))}
              />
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
        {nodes.length === 0 && schema && <p className="search-canvas-empty">Start with + New search, or + New item.</p>}
      </search-canvas-surface>
    </search-canvas-view>
  )
}

export default SearchCanvasView

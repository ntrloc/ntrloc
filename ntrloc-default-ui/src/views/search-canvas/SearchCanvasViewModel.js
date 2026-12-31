/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
import { useEffect, useLayoutEffect, useRef, useState } from 'react'
import { fetchMe } from '../../global/delegate/AccountDelegate'
import { fetchItem } from '../../global/delegate/ProjectionDelegate'
import { fetchCreateSchema, fetchProjectionSchema } from '../../global/delegate/SchemaDelegate'
import { useWorkspace } from '../../global/viewmodel/WorkspaceContext'
import { releaseAdd } from './binaryModel'
import { binaryExpansion, boxesOf, brokenOut, broughtOut, broughtOutcome, expansion, moved, reasonsElsewhere, stacked } from './canvasModel'
import { requirementsByItem, waysByItem } from './changeRequest'
import { usePendingChangeViewModel } from './PendingChangeViewModel'

const MIN_ZOOM = 0.3
const MAX_ZOOM = 2

let nextId = 1
// Each node brought to the front, or added, goes above all the others.
let topZ = 1
const newId = () => nextId++
const nextZ = () => ++topZ

/**
 * The search canvas: the schemas (what can be searched, what can be created), its nodes and the lines between them
 * (canvasModel), the view onto it (panned by x/y, zoomed), which node is selected and which search is maximized, and the
 * pending change (PendingChangeViewModel). It reads from the tab's workspace; in a sandbox it's read-only (items can't be
 * changed there yet), and while a change is pending the workspace stays as it is. canvasRef: the surface, for the
 * wheel, its size and pointer positions.
 */
export function useSearchCanvasViewModel(canvasRef) {
  const [schema, setSchema] = useState(null)
  // What the user may create: drafts' types, the properties they may fill and their binary links.
  const [createSchema, setCreateSchema] = useState(null)
  const [error, setError] = useState(null)
  const [nodes, setNodes] = useState([])
  const [lines, setLines] = useState([])
  // Nodes' sizes, for where their lines meet them.
  const [sizes, setSizes] = useState({})
  const nodesRef = useRef(nodes)
  nodesRef.current = nodes
  const linesRef = useRef(lines)
  linesRef.current = lines
  const [view, setView] = useState({ x: 0, y: 0, zoom: 1 })
  const [selectedId, setSelectedId] = useState(null)
  const [maximizedId, setMaximizedId] = useState(null)
  const [surfaceSize, setSurfaceSize] = useState({ width: 0, height: 0 })
  const viewRef = useRef(view)
  viewRef.current = view
  const maximizedRef = useRef(maximizedId)
  maximizedRef.current = maximizedId
  // The result being dragged out of a search, and how that search showed it.
  const pulling = useRef(null)
  const workspace = useWorkspace()
  const { sandboxId, key } = workspace
  const change = usePendingChangeViewModel(schema, nodes, setNodes, sizes, setLines)

  // A pending change belongs to where it was made: the workspace waits until it's saved or discarded.
  const { setLocked } = workspace
  useEffect(() => setLocked(change.pending), [change.pending, setLocked])
  // Where the pointer is, in canvas units, while a link is being made: where its arrow points.
  const [pointer, setPointer] = useState(null)
  // Items being fetched to be brought out, so an answer that comes again meanwhile doesn't bring one out twice.
  const bringing = useRef(new Set())
  // The binary shown over the canvas ({ binary, title, path: how it was reached, to put it on the canvas }), until closed.
  const [preview, setPreview] = useState(null)

  useEffect(() => {
    if (!preview) return
    const close = (e) => e.key === 'Escape' && setPreview(null)
    document.addEventListener('keydown', close)
    return () => document.removeEventListener('keydown', close)
  }, [preview])

  // Whether the user is an admin, who may have an item's categories decided again.
  const [isAdmin, setIsAdmin] = useState(false)

  // As whoever the tab acts as: an admin acting for someone else isn't one here.
  useEffect(() => {
    fetchMe({ actedAs: true })
      .then((me) => setIsAdmin(me?.isAdmin === true))
      .catch(() => setIsAdmin(false))
  }, [key])

  // The schema of where the tab works, as whom; what may be created only in live. Nothing is edited across a change.
  useEffect(() => {
    setNodes((all) => (all.some((n) => n.editing) ? all.map((n) => ({ ...n, editing: false })) : all))
    fetchProjectionSchema(sandboxId).then(setSchema, (e) => setError(e.message))
    if (sandboxId) setCreateSchema(null)
    else fetchCreateSchema().then(setCreateSchema, (e) => setError(e.message))
    // The key stands for the sandbox and whom the tab acts as.
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [key])

  useEffect(() => {
    const el = canvasRef.current
    if (!el) return
    const observer = new ResizeObserver(([entry]) => setSurfaceSize({ width: entry.contentRect.width, height: entry.contentRect.height }))
    observer.observe(el)
    return () => observer.disconnect()
  }, [canvasRef])

  // Scrolling pans, Ctrl/Cmd+scroll zooms; over the selected search (or a selected node resized too small for what it
  // shows), the wheel scrolls that instead; maximized, the canvas holds still and the wheel scrolls the search's results.
  useEffect(() => {
    const el = canvasRef.current
    if (!el) return
    function onWheel(event) {
      if (event.target.closest('criterion-counts, display-menu-panel')) return
      if (maximizedRef.current !== null) {
        event.preventDefault()
        el.querySelector('search-node[data-maximized] search-node-scroll')?.scrollBy(event.deltaX, event.deltaY)
        return
      }
      const zooming = event.ctrlKey || event.metaKey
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
  }, [canvasRef])

  // Broken-out items stack in a column by their real heights, as their sizes come in.
  useLayoutEffect(() => {
    const next = stacked(nodes, sizes)
    if (next) setNodes(next)
  }, [nodes, sizes])

  /**
   * Whatever the pending change leaves short of something (a cover a delete would leave without its product, say), and
   * has no node of its own, is brought out beside an item on the canvas it's linked to, with that link's line, so it can
   * show what it needs and offer the ways out. One brought out and left alone (not moved, changed, linked or deleted) goes
   * again once nothing's needed of it: when the delete that called for it is undone, say.
   */
  useEffect(() => {
    if (!schema) return
    const requirements = change.validation?.requirements ?? []
    const touched = (n) =>
      n.expanded ||
      change.edits[n.item.itemId] ||
      change.deletes[n.item.itemId] ||
      change.links.some((l) => l.from === n.id || l.to === n.id) ||
      Object.values(change.linkChanges).some((c) => c.ends.includes(n.item.itemId))
    const all = nodesRef.current
    const { kept, going } = broughtOutcome(all, new Set(requirements.map((r) => r.subject.item)), touched)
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
        .then((full) => {
          const out = broughtOut({ nodes: nodesRef.current, schema, sizes, full, newId, nextZ })
          if (!out) return
          setNodes((current) => [...current, out.node])
          setLines((current) => [...current, out.line])
        })
        .catch(() => {})
        .finally(() => bringing.current.delete(itemId))
    }
    // Only a new answer from the server calls for this.
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [change.validation, schema])

  /** A press on the background deselects, and dragging from there pans; not while a search is maximized. */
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

  /** A pointer position in canvas units. */
  function canvasPoint(event) {
    const rect = canvasRef.current.getBoundingClientRect()
    const current = viewRef.current
    return { x: current.x + (event.clientX - rect.left) / current.zoom, y: current.y + (event.clientY - rect.top) / current.zoom }
  }

  /**
   * A new search, or a new item (a draft, part of the pending change), near the view's top-left, each a little further
   * down and right than the last.
   */
  function addNode(kind) {
    const offset = (nodes.length % 6) * 30
    const x = view.x + 40 / view.zoom + offset
    const y = view.y + 40 / view.zoom + offset
    const id = newId()
    const node = kind === 'draft' ? { id, kind, x, y, z: nextZ(), typeName: '', values: {} } : { id, kind, x, y, z: nextZ() }
    setNodes((all) => [...all, node])
    setSelectedId(id)
  }

  /** While a link is being made, a press anywhere finishes it on a lit node, or stops it. */
  function pressWhileLinking(event) {
    if (!change.linking) return
    event.stopPropagation()
    event.preventDefault()
    change.finishLink(Number(event.target.closest('[data-tile-id]')?.dataset.tileId))
  }

  function movePointer(event) {
    if (change.linking) setPointer(canvasPoint(event))
  }

  /** While a link is being made: 'target' for a node that could be its far end, 'dim' for one that couldn't. */
  function linkStateOf(node) {
    if (!change.linking || node.id === change.linking.from) return undefined
    return change.linking.targets.has(node.id) ? 'target' : 'dim'
  }

  const updateNode = (id, update) => setNodes((all) => all.map((n) => (n.id === id ? update(n) : n)))

  function chooseDraftType(id, typeName) {
    updateNode(id, (n) => ({ ...n, typeName, values: {}, binaries: {} }))
    change.forget(new Set([id]), nodes)
  }

  const setDraftValue = (id, name, value) => updateNode(id, (n) => ({ ...n, values: { ...n.values, [name]: value } }))

  /** Binaries for a draft to attach through a binary link (pending adds, binaryModel.newBinaryAdd). */
  const addDraftBinaries = (id, name, adds) =>
    updateNode(id, (n) => ({ ...n, binaries: { ...n.binaries, [name]: [...(n.binaries?.[name] ?? []), ...adds] } }))

  function removeDraftBinary(id, name, key) {
    updateNode(id, (n) => {
      n.binaries[name].filter((a) => a.key === key).forEach(releaseAdd)
      return { ...n, binaries: { ...n.binaries, [name]: n.binaries[name].filter((a) => a.key !== key) } }
    })
  }

  const setDraftBinaryValue = (id, name, key, path, value) =>
    updateNode(id, (n) => ({
      ...n,
      binaries: { ...n.binaries, [name]: n.binaries[name].map((a) => (a.key === key ? { ...a, values: { ...a.values, [path]: value } } : a)) },
    }))

  const toggleEditing = (id) => updateNode(id, (n) => ({ ...n, editing: !n.editing }))

  function pullOut(item, display) {
    pulling.current = { item, display }
  }

  /** A binary, being dragged out to be a binary node of its own; path: how it was reached (fetchLinkedBinaries). */
  function pullOutBinary(binary, path) {
    pulling.current = { binary, path }
  }

  function dragOver(event) {
    if (!pulling.current || event.target.closest('search-node, item-node, group-node, draft-node, binary-node')) return
    event.preventDefault()
    event.dataTransfer.dropEffect = 'copy'
  }

  /** A result dropped on empty canvas becomes an item node where it was let go. */
  function drop(event) {
    const pulled = pulling.current
    pulling.current = null
    if (!pulled || event.target.closest('search-node, item-node, group-node, draft-node, binary-node')) return
    event.preventDefault()
    const { x, y } = canvasPoint(event)
    const id = newId()
    if (pulled.binary) {
      setNodes((all) => [...all, { id, kind: 'binary', x, y, z: nextZ(), binary: pulled.binary, path: pulled.path }])
      setSelectedId(id)
      return
    }
    // It loads in full (binaries and all, which a search's results don't have), shown meanwhile as it came.
    setNodes((all) => [...all, { id, kind: 'item', x, y, z: nextZ(), item: pulled.item, display: pulled.display, load: true }])
    setSelectedId(id)
  }

  const endPull = () => (pulling.current = null)

  /** Breaks an item's shown links out onto the canvas (canvasModel.expansion). */
  function expand(parentId, item, display) {
    const all = nodesRef.current
    const out = expansion({ nodes: all, lines: linesRef.current, schema, sizes, parentId, item, display, newId, nextZ })
    setNodes([...all.map((n) => (n.id === parentId ? { ...n, expanded: true } : n)), ...out.nodes])
    setLines([...linesRef.current, ...out.lines])
  }

  /** A binary node near the view's top-left, for a binary shown over the canvas. */
  function placeBinary(binary, path) {
    const id = newId()
    setNodes((all) => [...all, { id, kind: 'binary', x: view.x + 60 / view.zoom, y: view.y + 60 / view.zoom, z: nextZ(), binary, path }])
    setSelectedId(id)
    setPreview(null)
  }

  /** Breaks a binary node's holders out onto the canvas (canvasModel.binaryExpansion). */
  function expandBinary(nodeId, holders) {
    const all = nodesRef.current
    const out = binaryExpansion({ nodes: all, lines: linesRef.current, sizes, binaryNodeId: nodeId, holders, newId, nextZ })
    setNodes([...all.map((n) => (n.id === nodeId ? { ...n, expanded: true } : n)), ...out.nodes])
    setLines([...linesRef.current, ...out.lines])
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

  function moveNode(id, dx, dy) {
    setNodes((all) => moved(all, id, dx / viewRef.current.zoom, dy / viewRef.current.zoom))
  }

  /**
   * Raises a node above the others by its stacking order, never by moving its element: moving it would take focus from
   * a field inside it and lose a click in progress.
   */
  function bringToFront(id) {
    setNodes((all) => {
      const node = all.find((n) => n.id === id)
      if (!node || node.z === topZ) return all
      const z = nextZ()
      return all.map((n) => (n.id === id ? { ...n, z } : n))
    })
  }

  function focus(id) {
    bringToFront(id)
    setSelectedId(id)
  }

  function toggleMaximize(id) {
    const maximized = id === maximizedId
    if (!maximized) focus(id)
    setMaximizedId(maximized ? null : id)
  }

  const reportSize = (id, size) => setSizes((all) => ({ ...all, [id]: size }))

  const reasons = requirementsByItem(change.validation)

  return {
    schema,
    createSchema,
    error,
    nodes,
    lines,
    view,
    surfaceSize,
    selectedId,
    maximizedId,
    pointer,
    change,
    boxes: boxesOf(nodes, sizes),
    reasons,
    ways: waysByItem(change.validation),
    // What the change needs of items with no node to show it on.
    elsewhere: reasonsElsewhere(nodes, reasons),
    draftTypes: createSchema?.items ?? [],
    editingIds: new Set(nodes.filter((n) => n.editing).map((n) => n.id)),
    deletedIds: new Set(nodes.filter((n) => n.kind === 'item' && change.deletes[n.item.itemId]).map((n) => n.id)),
    linkStateOf,
    startPan,
    pressWhileLinking,
    movePointer,
    addNode,
    chooseDraftType,
    setDraftValue,
    addDraftBinaries,
    removeDraftBinary,
    setDraftBinaryValue,
    toggleEditing,
    pullOut,
    pullOutBinary,
    placeBinary,
    expandBinary,
    dragOver,
    drop,
    endPull,
    expand,
    collapse,
    close,
    moveNode,
    focus,
    toggleMaximize,
    reportSize,
    isAdmin,
    readOnly: Boolean(sandboxId),
    sandboxName: workspace.sandboxName,
    preview,
    showPreview: (binary, title, path = null) => setPreview({ binary, title, path }),
    closePreview: () => setPreview(null),
    // The pending change's binaries on existing items, as item nodes take them (BinarySections).
    binaries: {
      adds: change.binaryAdds,
      changes: change.binaryChanges,
      add: change.addBinaries,
      removeAdd: change.removeBinaryAdd,
      setAddValue: change.setBinaryAddValue,
      edit: change.editHeldBinary,
      detach: change.detachBinary,
      keep: change.keepBinary,
    },
  }
}

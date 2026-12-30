/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
import Button from '@ntrloc/ui-controls/button/Button'
import IconButton from '@ntrloc/ui-controls/icon-button/IconButton'
import { useEffect, useMemo, useRef, useState } from 'react'
import { submitMutation, validateMutation } from '../../global/api'
import CreateTileView, { Field } from './CreateTileView'
import {
  alreadyLinked,
  createRequest,
  isA,
  linkPropertiesOf,
  refOf,
  requirementsByDraft,
  typeNameOf,
  typeOf,
} from './createRequest'
import { dragNode } from './dragNode'
import { centre, exit } from './lineGeometry'
import { startResize } from './tileLayout'
import { useReportedSize } from './useReportedSize'

/** How long the request has to stay unchanged before it's checked again. */
const CHECK_DELAY_MS = 300
const TILE_WIDTH = 300
// Room for three tiles a row, with a link's box between neighbours.
const TILE_GAP = 140
const OPENING_SIZE = { width: 24 * 2 + TILE_WIDTH * 3 + TILE_GAP * 2, height: 680 }
const MIN_SIZE = { width: 420, height: 300 }

let nextTileId = 1
let topTileZ = 1

const newDraft = (x, y) => ({ id: nextTileId++, kind: 'draft', typeName: '', values: {}, x, y, z: ++topTileZ })

/** Where the next new item goes: along a row, three to a row, then the next row down, offset so its lines stay clear. */
function nextPlace(tiles) {
  const n = tiles.length
  return { x: 24 + (n % 3) * (TILE_WIDTH + TILE_GAP), y: 24 + (n % 3) * 40 + Math.floor(n / 3) * 320 }
}

// A link's box: its width, and its height by how many properties it shows; and the clear space either side of it.
const LINK_BOX_WIDTH = 200
const linkBoxRoom = (properties) => ({ width: LINK_BOX_WIDTH, height: 40 + properties * 64, margin: 48 })

const overlap = (a, b) => a.x < b.x + b.width && b.x < a.x + a.width && a.y < b.y + b.height && b.y < a.y + a.height

/** Where a link's box sits between two tiles, with its clear space around it: centred between their facing edges. */
function boxSpot(from, to, room) {
  const a = exit(from, centre(to))
  const b = exit(to, centre(from))
  const mid = { x: (a.x + b.x) / 2, y: (a.y + b.y) / 2 }
  return { x: mid.x - room.width / 2 - room.margin, y: mid.y - room.height / 2 - room.margin, width: room.width + room.margin * 2, height: room.height + room.margin * 2 }
}

/**
 * How far tile `to` moves so a link's box, and the space around it, clears both ends: straight away from `from`, along
 * the line between them, as far as it takes. Null when there's room already.
 */
function makeRoom(from, to, room) {
  if (!from || !to) return null
  const a = centre(from)
  const b = centre(to)
  const length = Math.hypot(b.x - a.x, b.y - a.y)
  const u = length ? { x: (b.x - a.x) / length, y: (b.y - a.y) / length } : { x: 1, y: 0 }
  let box = to
  for (let i = 0; i < 200; i++) {
    const spot = boxSpot(from, box, room)
    if (!overlap(spot, from) && !overlap(spot, box) && !overlap(from, box)) break
    box = { ...box, x: box.x + u.x * 20, y: box.y + u.y * 20 }
  }
  return box === to ? null : { dx: box.x - to.x, dy: box.y - to.y }
}

const TILE_CLEARANCE = 24

/**
 * How far to move box `b` so it no longer overlaps `a`: out by the shortest way, unless that would take it past the
 * node's top or left edge, in which case out the other way.
 */
function outOf(a, b) {
  const ways = [
    { dx: a.x + a.width - b.x, dy: 0 },
    { dx: a.x - (b.x + b.width), dy: 0 },
    { dx: 0, dy: a.y + a.height - b.y },
    { dx: 0, dy: a.y - (b.y + b.height) },
  ].filter((w) => b.x + w.dx >= 0 && b.y + w.dy >= 0)
  return ways.sort((p, q) => Math.abs(p.dx + p.dy) - Math.abs(q.dx + q.dy))[0] ?? { dx: a.x + a.width - b.x, dy: 0 }
}

/**
 * Lays the tiles out so every link's box fits between its ends, with room around it: each link's far end moves away
 * from its near end until there's room (or, against the node's top or left edge, the near end moves back); a tile in a
 * box's way moves out of it; two boxes in each other's way move apart; tiles that overlap move apart. Repeated until
 * nothing moves. positions: id to { x, y },
 * changed in place; sizes: id to { width, height }; roomOf(link): its box's room.
 */
function layOut(positions, sizes, links, roomOf) {
  const ids = Object.keys(positions).map(Number).filter((id) => sizes[id])
  const box = (id) => ({ ...positions[id], ...sizes[id] })
  const grown = (b) => ({ x: b.x - TILE_CLEARANCE, y: b.y - TILE_CLEARANCE, width: b.width + TILE_CLEARANCE * 2, height: b.height + TILE_CLEARANCE * 2 })
  const shift = (id, d) => (positions[id] = { x: positions[id].x + d.dx, y: positions[id].y + d.dy })
  for (let pass = 0; pass < 40; pass++) {
    let moved = false
    for (const link of links) {
      if (!sizes[link.from] || !sizes[link.to]) continue
      const room = roomOf(link)
      const apart = makeRoom(box(link.from), box(link.to), room)
      if (apart) {
        const to = positions[link.to]
        const back = { dx: Math.max(0, -(to.x + apart.dx)), dy: Math.max(0, -(to.y + apart.dy)) }
        shift(link.to, { dx: apart.dx + back.dx, dy: apart.dy + back.dy })
        if (back.dx || back.dy) shift(link.from, back)
        moved = true
      }
      const spot = boxSpot(box(link.from), box(link.to), room)
      for (const id of ids) {
        if (id === link.from || id === link.to || !overlap(spot, box(id))) continue
        shift(id, outOf(spot, box(id)))
        moved = true
      }
    }
    // Two boxes in each other's way: the second link's far end moves, taking its box (at half the distance) with it.
    const spots = links.filter((l) => sizes[l.from] && sizes[l.to]).map((l) => [l, boxSpot(box(l.from), box(l.to), roomOf(l))])
    for (let i = 0; i < spots.length; i++) {
      for (let j = i + 1; j < spots.length; j++) {
        if (!overlap(spots[i][1], spots[j][1])) continue
        const d = outOf(spots[i][1], spots[j][1])
        shift(spots[j][0].to, { dx: d.dx * 2, dy: d.dy * 2 })
        moved = true
      }
    }
    for (const a of ids) {
      for (const b of ids) {
        if (a >= b || !overlap(grown(box(a)), box(b))) continue
        shift(b, outOf(grown(box(a)), box(b)))
        moved = true
      }
    }
    if (!moved) break
  }
}

/** The lines between the tiles, each through its link's box of properties, and the arrow of a link being made. */
function CreateLinksView({ schema, tiles, links, boxes, linking, pointer, onValue, onRemove }) {
  const byId = new Map(tiles.map((t) => [t.id, t]))
  const drawn = links.flatMap((link) => {
    const from = boxes[link.from]
    const to = boxes[link.to]
    if (!from || !to) return []
    const a = exit(from, centre(to))
    const b = exit(to, centre(from))
    return [{ link, a, b, middle: { x: (a.x + b.x) / 2, y: (a.y + b.y) / 2 } }]
  })
  const arrowFrom = linking && boxes[linking.from] && pointer ? exit(boxes[linking.from], pointer) : null
  return (
    <>
      <svg className="create-lines" aria-hidden="true">
        <defs>
          <marker id="create-arrowhead" viewBox="0 0 10 10" refX="9" refY="5" markerWidth="8" markerHeight="8" orient="auto-start-reverse">
            <path d="M0 0 10 5 0 10z" />
          </marker>
        </defs>
        {drawn.map(({ link, a, b }) => (
          <line key={link.id} x1={a.x} y1={a.y} x2={b.x} y2={b.y} />
        ))}
      </svg>
      {/* Over everything, tiles included, so it's never lost behind one on its way. */}
      {arrowFrom && (
        <svg className="create-lines create-arrow-layer" aria-hidden="true">
          <line className="create-arrow" x1={arrowFrom.x} y1={arrowFrom.y} x2={pointer.x} y2={pointer.y} markerEnd="url(#create-arrowhead)" />
        </svg>
      )}
      {drawn.map(({ link, middle }) => {
        const from = byId.get(link.from)
        return (
          <create-link-box key={link.id} style={{ left: middle.x, top: middle.y }}>
            <create-link-box-header>
              <span>{link.name}</span>
              <IconButton icon="x" label={`Remove this ${link.name} link`} onClick={() => onRemove(link.id)} />
            </create-link-box-header>
            {linkPropertiesOf(schema, from, link.name).map((p) => (
              <Field key={p.name} property={p} value={link.values[p.name]} onChange={(v) => onValue(link.id, p.name, v)} />
            ))}
          </create-link-box>
        )
      })}
    </>
  )
}

/**
 * A create on the canvas: a canvas of its own, holding what's being made and submitted together as one request. New
 * items are added with + Add item, each its own tile, its type chosen in its header; existing items join by being
 * dragged in from a search or the canvas. A tile's "Link …" button starts a link: an arrow follows the pointer, the
 * tiles that could be its far end light up, and a click on one makes the link (Escape, or a click elsewhere, doesn't).
 * Each link is a line through a box of its own properties, where it's also removed. What the request still needs is
 * shown on the tile it's about. Once made, the new items go onto the canvas where this node was, laid out as they were
 * here, each collapsed (what it's linked to nested in it), and the node goes.
 */
function CreateNodeView({ node, schema, zoom, selected, onMove, onFocus, onClose, takePulled, onPullOut, onCreated, onSize }) {
  const types = schema?.items.filter((t) => !t.abstractType) ?? []
  const [tiles, setTiles] = useState(() => [newDraft(24, 24)])
  const [links, setLinks] = useState([])
  const [tileSizes, setTileSizes] = useState({})
  const [linking, setLinking] = useState(null)
  const [pointer, setPointer] = useState(null)
  const [size, setSize] = useState(OPENING_SIZE)
  const [validation, setValidation] = useState(null)
  const [busy, setBusy] = useState(false)
  const [problems, setProblems] = useState([])
  const areaRef = useRef(null)
  const ref = useReportedSize(onSize)

  const request = useMemo(() => (schema ? createRequest(schema, tiles, links) : null), [schema, tiles, links])
  const requestKey = JSON.stringify(request)
  useEffect(() => {
    if (!request || request.items.length + request.itemLinks.length === 0) {
      setValidation(null)
      return
    }
    let current = true
    const timer = setTimeout(() => {
      validateMutation(request).then(
        (result) => current && setValidation(result),
        (e) => current && setValidation({ ready: false, problems: [{ path: '', message: e.message }] }),
      )
    }, CHECK_DELAY_MS)
    return () => {
      current = false
      clearTimeout(timer)
    }
    // The request matters only through what it says, which requestKey stands for: moving a tile doesn't change it.
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [requestKey])

  useEffect(() => {
    if (!linking) return
    const cancel = (e) => e.key === 'Escape' && setLinking(null)
    document.addEventListener('keydown', cancel)
    return () => document.removeEventListener('keydown', cancel)
  }, [linking])

  /** A pointer position in this node's own canvas units. */
  function local(event) {
    const rect = areaRef.current.getBoundingClientRect()
    return { x: (event.clientX - rect.left) / zoom, y: (event.clientY - rect.top) / zoom }
  }

  const changeTile = (id, change) => setTiles((all) => all.map((t) => (t.id === id ? { ...t, ...change(t) } : t)))
  const raise = (id) => changeTile(id, () => ({ z: ++topTileZ }))

  function addDraft() {
    setTiles((all) => [...all, newDraft(nextPlace(all).x, nextPlace(all).y)])
  }

  function removeTile(id) {
    setTiles((all) => all.filter((t) => t.id !== id))
    setLinks((all) => all.filter((l) => l.from !== id && l.to !== id))
    if (linking?.from === id) setLinking(null)
  }

  /** A new item's type: what it held and how it was linked were for the old type, so they go. */
  function chooseType(id, typeName) {
    changeTile(id, () => ({ typeName, values: {} }))
    setLinks((all) => all.filter((l) => l.from !== id && l.to !== id))
  }

  function startLink(tile, name) {
    const targets = typeOf(schema, tile).links[name].targets
    const eligible = tiles.filter((t) => t.id !== tile.id && typeNameOf(t) && isA(schema, typeNameOf(t), targets))
    setLinking({ from: tile.id, name, targets: new Set(eligible.filter((t) => !alreadyLinked(schema, links, tile, name, t)).map((t) => t.id)) })
    setPointer(null)
  }

  /** Room for every link's box between its ends, the new one included: the tiles move as little as it takes. */
  function makeRoomForLinks(allLinks) {
    const positions = Object.fromEntries(tiles.map((t) => [t.id, { x: t.x, y: t.y }]))
    const byId = new Map(tiles.map((t) => [t.id, t]))
    layOut(positions, tileSizes, allLinks, (l) => linkBoxRoom(linkPropertiesOf(schema, byId.get(l.from), l.name).length))
    setTiles((all) => all.map((t) => ({ ...t, ...positions[t.id] })))
    // The node grows to keep every tile in view.
    const extent = (axis, length) =>
      Math.max(...Object.entries(positions).map(([id, p]) => p[axis] + (tileSizes[id]?.[length] ?? 0))) + 24
    setSize((current) => ({ width: Math.max(current.width, extent('x', 'width')), height: Math.max(current.height, extent('y', 'height')) }))
  }

  /** While a link is being made, a press anywhere in the node either finishes it on a lit tile or cancels it. */
  function pressWhileLinking(event) {
    if (!linking) return
    event.stopPropagation()
    event.preventDefault()
    const targetId = Number(event.target.closest('create-tile')?.dataset.tileId)
    if (linking.targets.has(targetId)) {
      const allLinks = [...links, { id: `l${nextTileId++}`, from: linking.from, name: linking.name, to: targetId, values: {} }]
      setLinks(allLinks)
      makeRoomForLinks(allLinks)
    }
    setLinking(null)
  }

  function dragOver(event) {
    if (!takePulled()) return
    event.preventDefault()
    event.stopPropagation()
    event.dataTransfer.dropEffect = 'copy'
  }

  /**
   * An existing item dropped in becomes a tile where it was let go, showing what it showed where it came from; one
   * already here is just brought forward.
   */
  function drop(event) {
    const pulled = takePulled()
    if (!pulled) return
    const { item, display } = pulled
    event.preventDefault()
    event.stopPropagation()
    const here = tiles.find((t) => t.kind === 'existing' && t.item.itemId === item.itemId)
    if (here) return raise(here.id)
    const at = local(event)
    setTiles((all) => [...all, { id: nextTileId++, kind: 'existing', item, display, x: at.x - 40, y: at.y - 16, z: ++topTileZ }])
  }

  async function create() {
    setBusy(true)
    setProblems([])
    try {
      const response = await submitMutation(request)
      const itemIds = new Map(response.items.map((r) => [r.refId, r.itemId]))
      // Only what's new goes onto the canvas; what it's linked to, existing or new, shows nested in it, as usual.
      const made = tiles
        .filter((t) => t.kind === 'draft' && t.typeName)
        .map((t) => ({ x: t.x, y: t.y, item: { itemId: itemIds.get(refOf(t)), itemType: t.typeName, displayLabel: '' } }))
      // The canvas takes it from here, and removes this node.
      onCreated(made)
    } catch (e) {
      setProblems(e.problems?.length ? e.problems : [{ path: '', message: e.message }])
      setBusy(false)
    }
  }

  const reasons = requirementsByDraft(validation)
  const allProblems = [...(validation?.problems ?? []), ...problems]
  const boxes = Object.fromEntries(tiles.filter((t) => tileSizes[t.id]).map((t) => [t.id, { x: t.x, y: t.y, ...tileSizes[t.id] }]))
  const hasDraft = tiles.some((t) => t.kind === 'draft' && t.typeName)

  return (
    <create-node ref={ref} style={{ left: node.x, top: node.y, zIndex: node.z }} onPointerDown={onFocus} data-selected={selected ? '' : undefined}>
      <canvas-node-header onPointerDown={(e) => dragNode(e, onFocus, onMove)}>
        <span>Create items</span>
        <canvas-node-buttons>
          <IconButton icon="x" label="Close create" onClick={onClose} />
        </canvas-node-buttons>
      </canvas-node-header>
      <create-node-toolbar>
        <Button variant="secondary" icon="plus" onClick={addDraft} disabled={!schema}>
          Add item
        </Button>
        {linking && <span className="create-linking-hint">Click a lit item to link it as {linking.name} · Escape to cancel</span>}
      </create-node-toolbar>
      <create-node-area
        ref={areaRef}
        style={{ width: size.width, height: size.height }}
        data-linking={linking ? '' : undefined}
        onPointerDownCapture={pressWhileLinking}
        onPointerMove={(e) => linking && setPointer(local(e))}
        onDragOver={dragOver}
        onDrop={drop}
      >
        {schema && (
          <CreateLinksView
            schema={schema}
            tiles={tiles}
            links={links}
            boxes={boxes}
            linking={linking}
            pointer={pointer}
            onValue={(id, name, value) => setLinks((all) => all.map((l) => (l.id === id ? { ...l, values: { ...l.values, [name]: value } } : l)))}
            onRemove={(id) => setLinks((all) => all.filter((l) => l.id !== id))}
          />
        )}
        {schema &&
          tiles.map((tile) => (
            <CreateTileView
              key={tile.id}
              tile={tile}
              schema={schema}
              types={types}
              reasons={tile.kind === 'draft' ? reasons[`$${refOf(tile)}`] : undefined}
              linking={linking}
              onMove={(dx, dy) => changeTile(tile.id, (t) => ({ x: t.x + dx / zoom, y: t.y + dy / zoom }))}
              onFocus={() => raise(tile.id)}
              onRemove={() => removeTile(tile.id)}
              onChooseType={(typeName) => chooseType(tile.id, typeName)}
              onValue={(name, value) => changeTile(tile.id, (t) => ({ values: { ...t.values, [name]: value } }))}
              onDisplay={(display) => changeTile(tile.id, () => ({ display }))}
              onPullOut={onPullOut}
              onStartLink={(name) => startLink(tile, name)}
              onSize={(s) => setTileSizes((all) => ({ ...all, [tile.id]: s }))}
            />
          ))}
      </create-node-area>
      <create-node-footer>
        {allProblems.map((p) => (
          <p key={`${p.path}:${p.message}`} className="create-reason">
            {p.message}
          </p>
        ))}
        <Button className="create-node-submit" onClick={create} disabled={!hasDraft || busy || !validation?.ready}>
          {busy ? 'Creating…' : 'Create'}
        </Button>
      </create-node-footer>
      <search-node-grip
        onPointerDown={(e) => {
          onFocus()
          startResize(e, size, zoom, setSize, MIN_SIZE)
        }}
        aria-label="Resize create"
      />
    </create-node>
  )
}

export default CreateNodeView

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
  typedProperties,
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
        {arrowFrom && <line className="create-arrow" x1={arrowFrom.x} y1={arrowFrom.y} x2={pointer.x} y2={pointer.y} markerEnd="url(#create-arrowhead)" />}
      </svg>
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
 * shown on the tile it's about. Once made, everything goes onto the canvas, laid out as it was here, and the node
 * starts again.
 */
function CreateNodeView({ node, schema, zoom, selected, onMove, onFocus, onClose, takePulled, onCreated, onSize }) {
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
  const [created, setCreated] = useState(null)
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
    setCreated(null)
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
    setCreated(null)
  }

  function startLink(tile, name) {
    const targets = typeOf(schema, tile).links[name].targets
    const eligible = tiles.filter((t) => t.id !== tile.id && typeNameOf(t) && isA(schema, typeNameOf(t), targets))
    setLinking({ from: tile.id, name, targets: new Set(eligible.filter((t) => !alreadyLinked(schema, links, tile, name, t)).map((t) => t.id)) })
    setPointer(null)
  }

  /** While a link is being made, a press anywhere in the node either finishes it on a lit tile or cancels it. */
  function pressWhileLinking(event) {
    if (!linking) return
    event.stopPropagation()
    event.preventDefault()
    const targetId = Number(event.target.closest('create-tile')?.dataset.tileId)
    if (linking.targets.has(targetId)) {
      setLinks((all) => [...all, { id: `l${nextTileId++}`, from: linking.from, name: linking.name, to: targetId, values: {} }])
    }
    setLinking(null)
  }

  function dragOver(event) {
    if (!takePulled()) return
    event.preventDefault()
    event.stopPropagation()
    event.dataTransfer.dropEffect = 'copy'
  }

  /** An existing item dropped in becomes a tile where it was let go; one already here is just brought forward. */
  function drop(event) {
    const item = takePulled()
    if (!item) return
    event.preventDefault()
    event.stopPropagation()
    const here = tiles.find((t) => t.kind === 'existing' && t.item.itemId === item.itemId)
    if (here) return raise(here.id)
    const at = local(event)
    setTiles((all) => [...all, { id: nextTileId++, kind: 'existing', item, x: at.x - 40, y: at.y - 16, z: ++topTileZ }])
  }

  async function create() {
    setBusy(true)
    setProblems([])
    try {
      const response = await submitMutation(request)
      const itemIds = new Map(response.items.map((r) => [r.refId, r.itemId]))
      const madeTiles = tiles
        .filter((t) => t.kind === 'existing' || t.typeName)
        .map((t) => ({
          tileId: t.id,
          x: t.x,
          y: t.y,
          existing: t.kind === 'existing',
          item: t.kind === 'existing' ? t.item : { itemId: itemIds.get(refOf(t)), itemType: t.typeName, displayLabel: '' },
        }))
      const byId = new Map(tiles.map((t) => [t.id, t]))
      const madeLinks = links.map((l, i) => {
        const from = byId.get(l.from)
        return {
          linkId: response.itemLinks[i]?.linkId ?? l.id,
          from: l.from,
          to: l.to,
          name: l.name,
          reverse: typeOf(schema, from)?.links?.[l.name]?.reverse ?? '',
          properties: Object.entries(typedProperties(l.values, linkPropertiesOf(schema, from, l.name))),
        }
      })
      onCreated({ tiles: madeTiles, links: madeLinks })
      const made = madeTiles.filter((t) => !t.existing).length
      setCreated(made === 1 ? "Created 1 item: it's on the canvas." : `Created ${made} items: they're on the canvas.`)
      setTiles([newDraft(24, 24)])
      setLinks([])
    } catch (e) {
      setProblems(e.problems?.length ? e.problems : [{ path: '', message: e.message }])
    } finally {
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
        {created && <p className="create-done">{created}</p>}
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

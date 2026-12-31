/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
import { refOf } from './changeRequest'
import { displayOptions } from './displayChoice'

/**
 * The canvas's nodes and lines, and what becomes of them, without React. A node is { id, kind, x, y, z, ... }: a search,
 * an item ({ item, display, load, expanded, editing, parentId, stack, brought, broughtBeside }), a group of one link's
 * items, or a draft. A line is { id: linkId, from, to, name, reverse, owner }, and for a link (not a group's line) values
 * (its properties), shown (those the display picked), ownerType (`from`'s type) and ends (the two items' ids). ids and
 * zs come from the caller (newId(), nextZ()).
 */

/** How far right of an item its broken-out linked items go, the space between them in their column, and between items brought out beside one. */
export const EXPAND_GAP = 280
export const STACK_GAP = 24
export const BESIDE_STEP = 260

/** What an item broke out: the nodes its expansion added, and what they in turn broke out. */
export function brokenOut(nodes, parentId) {
  const found = new Set()
  const gather = (id) =>
    nodes.filter((n) => n.parentId === id).forEach((n) => {
      found.add(n.id)
      gather(n.id)
    })
  gather(parentId)
  return found
}

/**
 * An item's shown links broken out, one link at a time: { nodes, lines }, the nodes and lines to add. Its linked items
 * not yet on the canvas go together as one group behind one line, or as a plain item node when there's only one; one
 * already there as an item node is joined to, not repeated, and a link already drawn isn't drawn again. Its shown binary
 * links likewise, each binary held a binary node of its own. New nodes stack to the item's right.
 */
export function expansion({ nodes, lines, schema, sizes, parentId, item, display, newId, nextZ }) {
  const parent = nodes.find((n) => n.id === parentId)
  const type = schema.items.find((t) => t.name === item.itemType)
  const linkOptions = displayOptions(schema, type).links
  const onCanvas = new Map(nodes.filter((n) => n.kind === 'item').map((n) => [n.item.itemId, n.id]))
  const drawn = new Set(lines.map((l) => l.id))
  const added = []
  const newLines = []
  const x = parent.x + (sizes[parentId]?.width ?? 300) + EXPAND_GAP
  // Stacked under the one before once sizes are known (stacked()), until moved by hand.
  const place = (node) => added.push({ ...node, x, y: parent.y, z: nextZ(), parentId, stack: added.length })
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
      const id = newId()
      onCanvas.set(fresh[0].item.itemId, id)
      place({ id, kind: 'item', item: fresh[0].item, display: null, load: true })
      line(fresh[0], id, true)
    } else if (fresh.length > 1) {
      // Each tile in a group is one link, carrying its own properties, so the group's line carries none.
      const id = newId()
      place({ id, kind: 'group', linkName: name, links: fresh, chosen, option: linkOptions.find((o) => o.name === name) })
      line(null, id, false)
    }
    undrawn.forEach((link) => drawn.add(link.linkId))
  }
  heldExpansion({ nodes, item, display, parentId, drawn, newId, place, newLines })
  return { nodes: added, lines: newLines }
}

/** expansion's binaries: each held through a shown binary link, a binary node (joining one already there) and a line. */
function heldExpansion({ nodes, item, display, parentId, drawn, newId, place, newLines }) {
  const binariesOnCanvas = new Map(nodes.filter((n) => n.kind === 'binary').map((n) => [n.binary.binaryId, n.id]))
  for (const [name, held] of Object.entries(item.binaries ?? {})) {
    if (!display.binaryLinks?.[name]?.shown) continue
    for (const h of held) {
      const id = heldLineId(h.link.linkId)
      if (drawn.has(id)) continue
      let to = binariesOnCanvas.get(h.binaryId)
      if (to === undefined) {
        to = newId()
        binariesOnCanvas.set(h.binaryId, to)
        place({ id: to, kind: 'binary', binary: h, path: { itemId: item.itemId, itemType: item.itemType, binaryLink: name, hops: [] } })
      }
      newLines.push({ id, from: parentId, to, name, reverse: '', ends: null, owner: parentId })
      drawn.add(id)
    }
  }
}

/** The line between an item and a binary it holds, by the binary link's linkId: the same whichever end drew it. */
const heldLineId = (linkId) => `held:${linkId}`

/** Broken-out items in a column by their real heights, each under the one before; null when none has to move. */
export function stacked(nodes, sizes) {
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
  return changed ? next : null
}

/**
 * A node moved by (dx, dy) canvas units. Moved by hand, it leaves its stack, and so does everything stacked under it;
 * one brought out is no longer only that.
 */
export function moved(nodes, id, dx, dy) {
  const node = nodes.find((n) => n.id === id)
  const leaving = (n) => n.id === id || (node?.stack !== undefined && n.parentId === node.parentId && n.stack > node.stack)
  return nodes.map((n) => {
    if (n.id === id) return { ...n, x: n.x + dx, y: n.y + dy, stack: undefined, brought: false }
    return leaving(n) ? { ...n, stack: undefined } : n
  })
}

/**
 * An item (loaded in full) brought out beside the first item on the canvas it's linked to, joined to it by that link:
 * { node, line }, or null when it's on the canvas already or linked to nothing there.
 */
export function broughtOut({ nodes, schema, sizes, full, newId, nextZ }) {
  const byItem = new Map(nodes.filter((n) => n.kind === 'item').map((n) => [n.item.itemId, n]))
  if (byItem.has(full.itemId)) return null
  const found = Object.entries(full.links ?? {})
    .flatMap(([name, list]) => list.map((link) => ({ name, link })))
    .find(({ link }) => byItem.has(link.item.itemId))
  if (!found) return null
  const anchor = byItem.get(found.link.item.itemId)
  const id = newId()
  const beside = nodes.filter((n) => n.broughtBeside === anchor.id).length
  return {
    node: {
      id,
      kind: 'item',
      x: anchor.x + (sizes[anchor.id]?.width ?? 300) + EXPAND_GAP,
      y: anchor.y + beside * BESIDE_STEP,
      z: nextZ(),
      item: full,
      display: null,
      brought: true,
      broughtBeside: anchor.id,
    },
    line: {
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
  }
}

/**
 * Of the items brought out, those to keep for good (`kept`: touched since, by `touched(node)`) and those to take away
 * (`going`: untouched, and no longer needed, `needed` being the items the pending change still needs something of).
 */
export function broughtOutcome(nodes, needed, touched) {
  const brought = nodes.filter((n) => n.kind === 'item' && n.brought)
  const kept = new Set(brought.filter(touched).map((n) => n.id))
  const going = new Set(brought.filter((n) => !kept.has(n.id) && !needed.has(n.item.itemId)).map((n) => n.id))
  return { kept, going }
}

/** Each sized node's box in canvas units: { x, y, width, height }, by id. */
export const boxesOf = (nodes, sizes) => Object.fromEntries(nodes.filter((n) => sizes[n.id]).map((n) => [n.id, { x: n.x, y: n.y, ...sizes[n.id] }]))

/** The keys the pending change's reasons go by for what's on the canvas: "$" + a draft's ref, an item's id. */
export const keysOnCanvas = (nodes) => new Set(nodes.flatMap(reasonKeysOf))

function reasonKeysOf(node) {
  if (node.kind === 'draft') return ['$' + refOf(node)]
  return node.kind === 'item' ? [node.item.itemId] : []
}

/** The reasons about items with no node on the canvas to show them, once each. */
export function reasonsElsewhere(nodes, reasons) {
  const onCanvas = keysOnCanvas(nodes)
  return [...new Set(Object.entries(reasons).filter(([item]) => !onCanvas.has(item)).flatMap(([, byWhat]) => Object.values(byWhat).flat()))]
}

/**
 * A binary node's holders broken out: { nodes, lines }. Holders already on the canvas as item nodes are joined to, not
 * repeated; the others become item nodes stacked to its right. Each line runs from the item to the binary, named by the
 * binary link the item holds it through. holders: [{ itemId, itemType, displayLabel, binaryLink, linkId }].
 */
export function binaryExpansion({ nodes, lines, sizes, binaryNodeId, holders, newId, nextZ }) {
  const parent = nodes.find((n) => n.id === binaryNodeId)
  const onCanvas = new Map(nodes.filter((n) => n.kind === 'item').map((n) => [n.item.itemId, n.id]))
  const drawn = new Set(lines.map((l) => l.id))
  const added = []
  const newLines = []
  const x = parent.x + (sizes[binaryNodeId]?.width ?? 300) + EXPAND_GAP
  for (const holder of holders) {
    const id = heldLineId(holder.linkId)
    if (drawn.has(id)) continue
    let itemNodeId = onCanvas.get(holder.itemId)
    if (itemNodeId === undefined) {
      itemNodeId = newId()
      onCanvas.set(holder.itemId, itemNodeId)
      const item = { itemId: holder.itemId, itemType: holder.itemType, displayLabel: holder.displayLabel }
      added.push({ id: itemNodeId, kind: 'item', x, y: parent.y, z: nextZ(), item, display: null, load: true, parentId: binaryNodeId, stack: added.length })
    }
    newLines.push({ id, from: itemNodeId, to: binaryNodeId, name: holder.binaryLink, reverse: '', ends: null, owner: binaryNodeId })
  }
  return { nodes: added, lines: newLines }
}

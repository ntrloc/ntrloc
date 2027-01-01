/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
import { refOf } from './changeRequest'
import { displayOptions } from './displayChoice'

/**
 * The canvas's nodes and lines, and what becomes of them, without React. A node is { id, kind, x, y, z, ... }: a search,
 * an item ({ item, display, load, editing, parentId, via, column, stack, brought, broughtBeside }), a group of one link's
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

/** What a node came out of its parent through, and so what collapses it: 'link:' or 'binary:' and the link's name. */
export const viaOf = (kind, name) => `${kind}:${name}`

/**
 * An item's shown links broken out (only: one of them, as viaOf names it; all, without): { nodes, lines }, the nodes and
 * lines to add. A link's items not yet on the canvas go together as one group node behind one line, or, when there's only
 * one, as an item node joined by its link's line; one already there as an item node is joined to, not repeated, and a
 * link already drawn isn't drawn again. Its shown binary links
 * likewise, each binary held a binary node of its own. New nodes stack in a column to the item's right, under any it
 * broke out before.
 */
export function expansion({ nodes, lines, schema, sizes, parentId, item, display, newId, nextZ, only = null }) {
  const parent = nodes.find((n) => n.id === parentId)
  const type = schema.items.find((t) => t.name === item.itemType)
  const linkOptions = displayOptions(schema, type).links
  const onCanvas = new Map(nodes.filter((n) => n.kind === 'item').map((n) => [n.item.itemId, n.id]))
  const drawn = new Set(lines.map((l) => l.id))
  const added = []
  const newLines = []
  const x = parent.x + (sizes[parentId]?.width ?? 300) + EXPAND_GAP
  const y = belowChildren(nodes, sizes, parent)
  const column = newId()
  // Stacked under the one before once sizes are known (stacked()), until moved by hand.
  const place = (node) => added.push({ ...node, x, y, z: nextZ(), parentId, column, stack: added.length })
  const wanted = (kind, name) => only === null || only === viaOf(kind, name)
  for (const [name, list] of Object.entries(item.links ?? {})) {
    const chosen = display.links[name]
    if (!chosen?.shown || !wanted('link', name)) continue
    const via = viaOf('link', name)
    const line = (link, to) => newLines.push({ ...linkLine(schema, { parentId, owner: item, link, name, chosen }, to), via })
    const undrawn = list.filter((link) => !drawn.has(link.linkId) && !inGroup(nodes, parentId, link.linkId))
    const fresh = undrawn.filter((link) => !onCanvas.has(link.item.itemId))
    undrawn.filter((link) => onCanvas.has(link.item.itemId)).forEach((link) => line(link, onCanvas.get(link.item.itemId)))
    if (fresh.length === 1) {
      const id = newId()
      onCanvas.set(fresh[0].item.itemId, id)
      place({ id, kind: 'item', item: fresh[0].item, display: null, load: true, via })
      line(fresh[0], id)
    } else if (fresh.length > 1) {
      // Each tile in a group is one link, carrying its own properties, so the group's line carries none.
      const id = newId()
      place({ id, kind: 'group', linkName: name, links: fresh, chosen, option: linkOptions.find((o) => o.name === name), via })
      const reverse = type?.links?.[name]?.reverse ?? ''
      newLines.push({ id: `group:${id}`, from: parentId, to: id, name, reverse, values: {}, shown: [], ownerType: item.itemType, ends: null, owner: parentId, via })
    }
    undrawn.forEach((link) => drawn.add(link.linkId))
  }
  heldExpansion({ nodes, item, display, parentId, drawn, newId, place, newLines, wanted })
  return { nodes: added, lines: newLines }
}

/** Whether a group node the item broke out holds this link already. */
const inGroup = (nodes, parentId, linkId) => nodes.some((n) => n.kind === 'group' && n.parentId === parentId && n.links.some((l) => l.linkId === linkId))

/** The links of an item node that are on the canvas: those its lines are, and those in the groups it broke out. */
export function linksOut(nodes, lines, nodeId) {
  const ids = new Set(lines.filter((l) => l.from === nodeId || l.to === nodeId).map((l) => l.id))
  nodes.filter((n) => n.kind === 'group' && n.parentId === nodeId).forEach((g) => g.links.forEach((l) => ids.add(l.linkId)))
  return ids
}

/** The links an item node broke out itself: its own lines', and its groups'. */
export function linksOwned(nodes, lines, nodeId) {
  const ids = new Set(lines.filter((l) => l.owner === nodeId).map((l) => l.id))
  nodes.filter((n) => n.kind === 'group' && n.parentId === nodeId).forEach((g) => g.links.forEach((l) => ids.add(l.linkId)))
  return ids
}

/** Where a new column of an item's broken-out nodes starts: under the lowest it broke out before, or level with it. */
function belowChildren(nodes, sizes, parent) {
  const bottoms = nodes.filter((n) => n.parentId === parent.id && sizes[n.id]).map((n) => n.y + sizes[n.id].height + STACK_GAP)
  return Math.max(parent.y, ...bottoms)
}

/** expansion's binaries: each held through a shown binary link, a binary node (joining one already there) and a line. */
function heldExpansion({ nodes, item, display, parentId, drawn, newId, place, newLines, wanted }) {
  const binariesOnCanvas = new Map(nodes.filter((n) => n.kind === 'binary').map((n) => [n.binary.binaryId, n.id]))
  for (const [name, held] of Object.entries(item.binaries ?? {})) {
    if (!display.binaryLinks?.[name]?.shown || !wanted('binary', name)) continue
    const via = viaOf('binary', name)
    for (const h of held) {
      const id = heldLineId(h.link.linkId)
      if (drawn.has(id)) continue
      let to = binariesOnCanvas.get(h.binaryId)
      if (to === undefined) {
        to = newId()
        binariesOnCanvas.set(h.binaryId, to)
        place({ id: to, kind: 'binary', binary: h, path: { itemId: item.itemId, itemType: item.itemType, binaryLink: name, hops: [] }, via })
      }
      newLines.push(heldLine(parentId, name, h, to, via))
      drawn.add(id)
    }
  }
}

/** The line between an item node and a binary node it holds, drawn by the item. */
export function heldLine(parentId, name, held, to, via) {
  return { id: heldLineId(held.link.linkId), from: parentId, to, name, reverse: '', ends: null, owner: parentId, via }
}

/**
 * What collapsing an item's links (only: one, as viaOf names it; all, without) takes away: the nodes it broke out
 * through them, with what those broke out in turn, and the lines it drew for them.
 */
export function linksCollapsed(nodes, lines, parentId, only = null) {
  const removed = new Set()
  for (const n of nodes) {
    if (n.parentId !== parentId || (only !== null && n.via !== only)) continue
    removed.add(n.id)
    brokenOut(nodes, n.id).forEach((id) => removed.add(id))
  }
  const gone = (l) => (l.owner === parentId && (only === null || l.via === only)) || removed.has(l.from) || removed.has(l.to)
  return { nodes: nodes.filter((n) => !removed.has(n.id)), lines: lines.filter((l) => !gone(l)), removed }
}

/** The line for one of an item node's links, to node `to`, as expansion draws it: via is { parentId, owner, link, name, chosen }. */
export function linkLine(schema, { parentId, owner, link, name, chosen }, to) {
  return {
    id: link.linkId,
    from: parentId,
    to,
    name,
    reverse: schema.items.find((t) => t.name === owner.itemType)?.links?.[name]?.reverse ?? '',
    values: link.properties ?? {},
    shown: [...(chosen?.linkProperties ?? [])],
    ownerType: owner.itemType,
    ends: [owner.itemId, link.item.itemId],
    owner: parentId,
  }
}

/** The line between an item and a binary it holds, by the binary link's linkId: the same whichever end drew it. */
export const heldLineId = (linkId) => `held:${linkId}`

/** Broken-out items in a column by their real heights, each under the one before; null when none has to move. */
export function stacked(nodes, sizes) {
  let changed = false
  const next = nodes.map((n) => {
    if (n.stack === undefined || n.stack === 0) return n
    const above = nodes.find((m) => m.parentId === n.parentId && m.column === n.column && m.stack === n.stack - 1)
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
  const leaving = (n) => n.id === id || (node?.stack !== undefined && n.parentId === node.parentId && n.column === node.column && n.stack > node.stack)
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

/** The line between two binaries, by their link's linkId: the same whichever end drew it. */
export const binaryLineId = (linkId) => `binaries:${linkId}`

/** The line from an item node holding a binary to the binary node, drawn by the binary node. */
export const holderLine = (binaryNodeId, holder, itemNodeId) => ({
  id: heldLineId(holder.linkId),
  from: itemNodeId,
  to: binaryNodeId,
  name: holder.binaryLink,
  reverse: '',
  ends: null,
  owner: binaryNodeId,
  via: HELD_BY,
})

/** The line from a binary node to a binary linked to it through link `name`. */
export const linkedBinaryLine = (binaryNodeId, name, link, to) => ({
  id: binaryLineId(link.linkId),
  from: binaryNodeId,
  to,
  name,
  reverse: '',
  ends: null,
  owner: binaryNodeId,
  via: viaOf('binary', name),
})

/** What a binary node broke its holders out through. */
export const HELD_BY = 'held'

/**
 * A binary node's sections broken out (only: one, HELD_BY or viaOf('binary', name); all, without): { nodes, lines }.
 * Holders already on the canvas as item nodes, and linked binaries already there as binary nodes, are joined to, not
 * repeated; the others become nodes stacked to its right, under any it broke out before. A holder's line runs from the
 * item, named by the binary link it holds the binary through; a linked binary's from this one, named by their link.
 * holders: [{ itemId, itemType, displayLabel, binaryLink, linkId }]; linked: [{ name, links: [{ linkId, binary }], path }].
 */
export function binaryExpansion({ nodes, lines, sizes, binaryNodeId, holders, linked = [], newId, nextZ, only = null }) {
  const parent = nodes.find((n) => n.id === binaryNodeId)
  const itemsOnCanvas = new Map(nodes.filter((n) => n.kind === 'item').map((n) => [n.item.itemId, n.id]))
  const binariesOnCanvas = new Map(nodes.filter((n) => n.kind === 'binary').map((n) => [n.binary.binaryId, n.id]))
  const drawn = new Set(lines.map((l) => l.id))
  const added = []
  const newLines = []
  const x = parent.x + (sizes[binaryNodeId]?.width ?? 300) + EXPAND_GAP
  const y = belowChildren(nodes, sizes, parent)
  const column = newId()
  const place = (node) => added.push({ ...node, x, y, z: nextZ(), parentId: binaryNodeId, column, stack: added.length })
  for (const { name, links, path } of linked) {
    const via = viaOf('binary', name)
    if (only !== null && only !== via) continue
    for (const link of links) {
      if (drawn.has(binaryLineId(link.linkId))) continue
      let to = binariesOnCanvas.get(link.binary.binaryId)
      if (to === undefined) {
        to = newId()
        binariesOnCanvas.set(link.binary.binaryId, to)
        place({ id: to, kind: 'binary', binary: link.binary, path, via })
      }
      newLines.push(linkedBinaryLine(binaryNodeId, name, link, to))
    }
  }
  if (only === null || only === HELD_BY) {
    for (const holder of holders) {
      if (drawn.has(heldLineId(holder.linkId))) continue
      let itemNodeId = itemsOnCanvas.get(holder.itemId)
      if (itemNodeId === undefined) {
        itemNodeId = newId()
        itemsOnCanvas.set(holder.itemId, itemNodeId)
        const item = { itemId: holder.itemId, itemType: holder.itemType, displayLabel: holder.displayLabel }
        place({ id: itemNodeId, kind: 'item', item, display: null, load: true, via: HELD_BY })
      }
      newLines.push(holderLine(binaryNodeId, holder, itemNodeId))
    }
  }
  return { nodes: added, lines: newLines }
}

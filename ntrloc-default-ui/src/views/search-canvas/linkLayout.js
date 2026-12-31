/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
import { centre, exit } from './lineGeometry'

// A link's box: its width, and its height by how many properties it shows; and the clear space either side of it.
const LINK_BOX_WIDTH = 200
export const linkBoxRoom = (properties) => ({ width: LINK_BOX_WIDTH, height: 40 + properties * 64, margin: 48 })

const overlap = (a, b) => a.x < b.x + b.width && b.x < a.x + a.width && a.y < b.y + b.height && b.y < a.y + a.height

/** Where a link's box sits between two nodes, with its clear space around it: centred between their facing edges. */
function boxSpot(from, to, room) {
  const a = exit(from, centre(to))
  const b = exit(to, centre(from))
  const mid = { x: (a.x + b.x) / 2, y: (a.y + b.y) / 2 }
  return { x: mid.x - room.width / 2 - room.margin, y: mid.y - room.height / 2 - room.margin, width: room.width + room.margin * 2, height: room.height + room.margin * 2 }
}

/**
 * How far node `to` moves so a link's box, and the space around it, clears both ends: straight away from `from`, along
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
  return ways.toSorted((p, q) => Math.abs(p.dx + p.dy) - Math.abs(q.dx + q.dy))[0] ?? { dx: a.x + a.width - b.x, dy: 0 }
}

/**
 * Lays the nodes out so every link's box fits between its ends, with room around it: each link's far end moves away
 * from its near end until there's room (or, against the node's top or left edge, the near end moves back); a node in a
 * box's way moves out of it; two boxes in each other's way move apart; nodes that overlap move apart. Repeated until
 * nothing moves. positions: id to { x, y },
 * changed in place; sizes: id to { width, height }; roomOf(link): its box's room.
 */
export function layOut(positions, sizes, links, roomOf) {
  const shown = links.filter((l) => sizes[l.from] && sizes[l.to])
  const layout = {
    ids: Object.keys(positions).map(Number).filter((id) => sizes[id]),
    box: (id) => ({ ...positions[id], ...sizes[id] }),
    shift: (id, d) => (positions[id] = { x: positions[id].x + d.dx, y: positions[id].y + d.dy }),
    positions,
    roomOf,
  }
  for (let pass = 0; pass < 40; pass++) {
    let moved = false
    for (const link of shown) moved = roomForLink(layout, link) || moved
    moved = boxesApart(layout, shown) || moved
    moved = nodesApart(layout) || moved
    if (!moved) break
  }
}

/** A link's far end moves away until its box fits (against the top or left edge, its near end moves back); then nodes in the box's way move out. */
function roomForLink({ ids, box, shift, positions, roomOf }, link) {
  let moved = false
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
  return moved
}

/** Two boxes in each other's way: the second link's far end moves, taking its box (at half the distance) with it. */
function boxesApart({ box, shift, roomOf }, links) {
  let moved = false
  const spots = links.map((l) => [l, boxSpot(box(l.from), box(l.to), roomOf(l))])
  for (let i = 0; i < spots.length; i++) {
    for (let j = i + 1; j < spots.length; j++) {
      if (!overlap(spots[i][1], spots[j][1])) continue
      const d = outOf(spots[i][1], spots[j][1])
      shift(spots[j][0].to, { dx: d.dx * 2, dy: d.dy * 2 })
      moved = true
    }
  }
  return moved
}

const grown = (b) => ({ x: b.x - TILE_CLEARANCE, y: b.y - TILE_CLEARANCE, width: b.width + TILE_CLEARANCE * 2, height: b.height + TILE_CLEARANCE * 2 })

/** Nodes that overlap (with clearance between them) move apart. */
function nodesApart({ ids, box, shift }) {
  let moved = false
  for (const a of ids) {
    for (const b of ids) {
      if (a >= b || !overlap(grown(box(a)), box(b))) continue
      shift(b, outOf(grown(box(a)), box(b)))
      moved = true
    }
  }
  return moved
}

/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */

/** A box's centre. */
export const centre = (box) => ({ x: box.x + box.width / 2, y: box.y + box.height / 2 })

/** Where the line from a box's centre towards a point leaves the box. */
export function exit(box, toward) {
  const c = centre(box)
  const dx = toward.x - c.x
  const dy = toward.y - c.y
  const t = Math.min(dx ? box.width / 2 / Math.abs(dx) : Infinity, dy ? box.height / 2 / Math.abs(dy) : Infinity)
  return t === Infinity ? c : { x: c.x + dx * t, y: c.y + dy * t }
}

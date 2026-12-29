/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */

/** Where the line from a box's centre towards a point leaves the box. */
function exit(box, toward) {
  const cx = box.x + box.width / 2
  const cy = box.y + box.height / 2
  const dx = toward.x - cx
  const dy = toward.y - cy
  const t = Math.min(dx ? box.width / 2 / Math.abs(dx) : Infinity, dy ? box.height / 2 / Math.abs(dy) : Infinity)
  return { x: cx + dx * t, y: cy + dy * t }
}

const centre = (box) => ({ x: box.x + box.width / 2, y: box.y + box.height / 2 })

/**
 * The links between broken-out items, as lines on the canvas: each end labelled with the link's name as seen from that
 * end's item, its properties in the middle. Lines join the boxes' edges, so the labels sit outside them.
 */
function LinkLinesView({ lines, boxes }) {
  return (
    <svg className="link-lines" aria-hidden="true">
      {lines.map((line) => {
        const from = boxes[line.from]
        const to = boxes[line.to]
        if (!from || !to) return null
        const a = exit(from, centre(to))
        const b = exit(to, centre(from))
        const length = Math.hypot(b.x - a.x, b.y - a.y) || 1
        const u = { x: (b.x - a.x) / length, y: (b.y - a.y) / length }
        // Labels sit just off the line, on its upper side.
        const n = u.x >= 0 ? { x: u.y, y: -u.x } : { x: -u.y, y: u.x }
        const near = (p, dir) => ({ x: p.x + dir * u.x * 48 + n.x * 10, y: p.y + dir * u.y * 48 + n.y * 10 })
        const fromLabel = near(a, 1)
        const toLabel = near(b, -1)
        const middle = { x: (a.x + b.x) / 2, y: (a.y + b.y) / 2 }
        return (
          <g key={line.id}>
            <line x1={a.x} y1={a.y} x2={b.x} y2={b.y} />
            <text x={fromLabel.x} y={fromLabel.y}>
              {line.name}
            </text>
            <text x={toLabel.x} y={toLabel.y}>
              {line.reverse}
            </text>
            {line.properties.length > 0 && (
              <text className="link-line-properties" x={middle.x} y={middle.y} dominantBaseline="middle">
                {line.properties.map(([name, value]) => `${name}: ${value}`).join(' · ')}
              </text>
            )}
          </g>
        )
      })}
    </svg>
  )
}

export default LinkLinesView

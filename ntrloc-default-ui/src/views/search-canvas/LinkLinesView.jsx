/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
import LinkBoxView from './LinkBoxView'
import { centre, exit } from './lineGeometry'

/**
 * The links between broken-out items, as lines on the canvas: each end labelled with the link's name as seen from that
 * end's item, while either end is hovered or selected (`labelled`), and midway the link's own box (LinkBoxView) with the properties the display picked; while either end is
 * being edited, that's where the link is edited or removed. A link to be removed, or to go with an item to be deleted
 * (an end in `gone`), is drawn as such until it's saved.
 * Lines join the boxes' edges, so the labels sit outside them. A group's line is only a line.
 */
function LinkLinesView({ lines, labelled, boxes, schema, editing, changes, gone, onEdit, onRemove, onRestore }) {
  const drawn = lines.flatMap((line) => {
    const from = boxes[line.from]
    const to = boxes[line.to]
    if (!from || !to) return []
    const a = exit(from, centre(to))
    const b = exit(to, centre(from))
    return [{ line, a, b, middle: { x: (a.x + b.x) / 2, y: (a.y + b.y) / 2 } }]
  })
  return (
    <>
      <svg className="link-lines" aria-hidden="true">
        {drawn.map(({ line, a, b }) => {
          const length = Math.hypot(b.x - a.x, b.y - a.y) || 1
          const u = { x: (b.x - a.x) / length, y: (b.y - a.y) / length }
          // Labels sit just off the line, on its upper side.
          const n = u.x >= 0 ? { x: u.y, y: -u.x } : { x: -u.y, y: u.x }
          const near = (p, dir) => ({ x: p.x + dir * u.x * 48 + n.x * 10, y: p.y + dir * u.y * 48 + n.y * 10 })
          const fromLabel = near(a, 1)
          const toLabel = near(b, -1)
          return (
            <g key={line.id} className={changes[line.id]?.removed || gone.has(line.from) || gone.has(line.to) ? 'link-line-removed' : undefined}>
              <line x1={a.x} y1={a.y} x2={b.x} y2={b.y} />
              {(labelled.has(line.from) || labelled.has(line.to)) && (
                <>
                  <text x={fromLabel.x} y={fromLabel.y}>
                    {line.name}
                  </text>
                  <text x={toLabel.x} y={toLabel.y}>
                    {line.reverse}
                  </text>
                </>
              )}
            </g>
          )
        })}
      </svg>
      {drawn
        .filter(({ line }) => line.ends)
        .map(({ line, middle }) => {
          const link = { linkId: line.id, ownerType: line.ownerType, name: line.name, ends: line.ends }
          const shown = new Set(line.shown)
          const going = gone.has(line.from) || gone.has(line.to)
          return (
            <LinkBoxView
              key={line.id}
              className="link-box-on-line"
              style={{ left: middle.x, top: middle.y }}
              names={line.shown}
              defs={(schema?.items.find((t) => t.name === line.ownerType)?.links?.[line.name]?.properties ?? []).filter((p) => shown.has(p.name))}
              values={line.values}
              change={going ? { values: {}, removed: true } : changes[line.id]}
              editing={!going && (editing.has(line.from) || editing.has(line.to))}
              label={line.name}
              onValue={(property, value, original) => onEdit(link, property, value, original)}
              onRemove={() => onRemove(link)}
              onRestore={() => onRestore(line.id)}
            />
          )
        })}
    </>
  )
}

export default LinkLinesView

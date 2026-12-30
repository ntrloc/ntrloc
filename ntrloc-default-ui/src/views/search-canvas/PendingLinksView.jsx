/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
import IconButton from '@ntrloc/ui-controls/icon-button/IconButton'
import { Field } from './FieldView'
import { linkPropertiesOf } from './changeRequest'
import { centre, exit } from './lineGeometry'

/**
 * The links waiting to be saved, as lines between the nodes they join, each through a box of its own properties where
 * it's also removed; and the arrow of a link being made, over everything so it's never lost behind a node.
 */
function PendingLinksView({ schema, tiles, links, boxes, linking, pointer, onValue, onRemove }) {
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
      <svg className="pending-lines" aria-hidden="true">
        <defs>
          <marker id="pending-arrowhead" viewBox="0 0 10 10" refX="9" refY="5" markerWidth="8" markerHeight="8" orient="auto-start-reverse">
            <path d="M0 0 10 5 0 10z" />
          </marker>
        </defs>
        {drawn.map(({ link, a, b }) => (
          <line key={link.id} x1={a.x} y1={a.y} x2={b.x} y2={b.y} />
        ))}
      </svg>
      {/* Over everything, tiles included, so it's never lost behind one on its way. */}
      {arrowFrom && (
        <svg className="pending-lines pending-arrow-layer" aria-hidden="true">
          <line className="pending-arrow" x1={arrowFrom.x} y1={arrowFrom.y} x2={pointer.x} y2={pointer.y} markerEnd="url(#pending-arrowhead)" />
        </svg>
      )}
      {drawn.map(({ link, middle }) => {
        const from = byId.get(link.from)
        return (
          <pending-link-box key={link.id} style={{ left: middle.x, top: middle.y }}>
            <pending-link-box-header>
              <span>{link.name}</span>
              <IconButton icon="x" label={`Remove this ${link.name} link`} onClick={() => onRemove(link.id)} />
            </pending-link-box-header>
            {linkPropertiesOf(schema, from, link.name).map((p) => (
              <Field key={p.name} property={p} value={link.values[p.name]} onChange={(v) => onValue(link.id, p.name, v)} />
            ))}
          </pending-link-box>
        )
      })}
    </>
  )
}

export default PendingLinksView

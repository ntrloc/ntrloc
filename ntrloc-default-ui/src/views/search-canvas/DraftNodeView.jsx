/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
import Button from '@ntrloc/ui-controls/button/Button'
import IconButton from '@ntrloc/ui-controls/icon-button/IconButton'
import Select from '@ntrloc/ui-controls/select/Select'
import { dragNode } from './dragNode'
import { Field, Reasons } from './FieldView'
import { typeColor } from './typeColor'
import { useReportedSize } from './useReportedSize'

/**
 * A new item on the canvas, not yet saved: its type chosen in its header, its properties typed in, one "Link …" button
 * per link its type has. Part of the pending change, saved with the rest of it. reasons: what the change still needs of
 * it. linkState: while a link is being made, 'target' when it could be the far end, 'dim' when it couldn't.
 */
function DraftNodeView({ node, schema, types, reasons, linkState, onMove, onFocus, onRemove, onChooseType, onValue, onStartLink, onSize }) {
  const ref = useReportedSize(onSize)
  const type = schema.items.find((t) => t.name === node.typeName)
  return (
    <draft-node
      ref={ref}
      data-tile-id={node.id}
      style={{ left: node.x, top: node.y, zIndex: node.z }}
      onPointerDown={onFocus}
      data-target={linkState === 'target' ? '' : undefined}
      data-dim={linkState === 'dim' ? '' : undefined}
    >
      <draft-node-header style={node.typeName ? { background: typeColor(node.typeName) } : undefined} onPointerDown={(e) => dragNode(e, onFocus, onMove)}>
        <span>New</span>
        <Select value={node.typeName} onChange={(e) => onChooseType(e.target.value)} aria-label="Item type">
          <option value="">choose a type…</option>
          {types.map((t) => (
            <option key={t.name} value={t.name}>
              {t.name}
            </option>
          ))}
        </Select>
        <IconButton icon="x" label="Remove this new item" onClick={onRemove} />
      </draft-node-header>
      <draft-node-body>
        {type?.properties.map((p) => (
          <change-field key={p.name}>
            <Field property={p} value={node.values[p.name]} onChange={(v) => onValue(p.name, v)} />
            <Reasons reasons={reasons?.[p.name]} />
          </change-field>
        ))}
        {Object.keys(type?.links ?? {}).map((name) => (
          <draft-node-link key={name}>
            <Button variant="ghost-secondary" icon="plus" onClick={() => onStartLink(name)}>
              Link {name}
            </Button>
            <Reasons reasons={reasons?.[`link:${name}`]} />
          </draft-node-link>
        ))}
      </draft-node-body>
    </draft-node>
  )
}

export default DraftNodeView

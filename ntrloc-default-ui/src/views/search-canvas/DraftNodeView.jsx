/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
import Button from '@ntrloc/ui-controls/button/Button'
import IconButton from '@ntrloc/ui-controls/icon-button/IconButton'
import Select from '@ntrloc/ui-controls/select/Select'
import BinarySlotView from './BinarySlotView'
import { dragNode } from './dragNode'
import { PropertyFields, Reasons } from './FieldView'
import { treeOf } from './propertyTree'
import { useTypeStyle } from './typeColor'
import { useReportedSize } from './useReportedSize'

/**
 * A new item on the canvas, not yet saved: its type chosen in its header, its properties typed in, one "Link …" button
 * per link its type has, and a slot per binary link for files to attach. types: what the user may create, from the create
schema, which also says which properties and binary links they may fill. Part of the pending change, saved with the
rest of it. reasons: what the change still needs of
 * it. linkState: while a link is being made, 'target' when it could be the far end, 'dim' when it couldn't.
 */
function DraftNodeView({ node, schema, types, reasons, linkState, onMove, onFocus, onRemove, onChooseType, onValue, onStartLink, onAddBinaries, onRemoveBinary, onBinaryValue, onSize }) {
  const ref = useReportedSize(onSize)
  const typeStyle = useTypeStyle()
  const type = types.find((t) => t.name === node.typeName)
  const links = schema.items.find((t) => t.name === node.typeName)?.links ?? {}
  return (
    <draft-node
      ref={ref}
      data-tile-id={node.id}
      style={{ left: node.x, top: node.y, zIndex: node.z }}
      onPointerDown={onFocus}
      data-target={linkState === 'target' ? '' : undefined}
      data-dim={linkState === 'dim' ? '' : undefined}
    >
      <draft-node-header style={node.typeName ? typeStyle(node.typeName) : undefined} onPointerDown={(e) => dragNode(e, onFocus, onMove)}>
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
        <PropertyFields
          tree={treeOf(type)}
          valueAt={(path) => node.values[path]}
          reasonsAt={(path) => reasons?.[path] ?? reasons?.[path.split('.').pop()]}
          onChange={onValue}
        />
        {Object.keys(links).map((name) => (
          <draft-node-link key={name}>
            <Button variant="ghost-secondary" icon="plus" onClick={() => onStartLink(name)}>
              Link {name}
            </Button>
            <Reasons reasons={reasons?.[`link:${name}`]} />
          </draft-node-link>
        ))}
        {Object.entries(type?.binaryLinks ?? {}).map(([name, link]) => {
          const adds = node.binaries?.[name] ?? []
          return (
            <BinarySlotView
              key={name}
              name={name}
              label={name}
              link={link}
              itemType={node.typeName}
              adds={adds}
              room={link.max == null ? null : link.max - adds.length}
              exclude={new Set(adds.filter((a) => a.binary).map((a) => a.binary.binaryId))}
              onAdd={(added) => onAddBinaries(name, added)}
              onRemove={(key) => onRemoveBinary(name, key)}
              onValue={(key, path, value) => onBinaryValue(name, key, path, value)}
            />
          )
        })}
      </draft-node-body>
    </draft-node>
  )
}

export default DraftNodeView

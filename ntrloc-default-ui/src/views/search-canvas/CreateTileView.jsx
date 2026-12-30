/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
import Button from '@ntrloc/ui-controls/button/Button'
import IconButton from '@ntrloc/ui-controls/icon-button/IconButton'
import Input from '@ntrloc/ui-controls/input/Input'
import Select from '@ntrloc/ui-controls/select/Select'
import Switch from '@ntrloc/ui-controls/switch/Switch'
import { dragNode } from './dragNode'
import { typeColor } from './typeColor'
import { useReportedSize } from './useReportedSize'

export function Reasons({ reasons }) {
  return reasons?.map((reason) => (
    <p key={reason} className="create-reason">
      {reason}
    </p>
  ))
}

/** A property's value, by its type: a list's values, a switch for a boolean, else typed in. */
export function Field({ property, value, onChange }) {
  if (property.type === 'BOOLEAN') return <Switch name={property.name} on={value === true} onChange={onChange} />
  if (property.values?.length) {
    return (
      <Input name={property.name}>
        <Select value={value ?? ''} onChange={(e) => onChange(e.target.value)} aria-label={property.name}>
          <option value="">—</option>
          {property.values.map((v) => {
            const option = typeof v === 'object' ? v : { value: v }
            return (
              <option key={option.value} value={option.value}>
                {option.label ?? option.value}
              </option>
            )
          })}
        </Select>
      </Input>
    )
  }
  const inputType = { INTEGER: 'number', DECIMAL: 'number', DATE: 'date' }[property.type] ?? 'text'
  return <Input name={property.name} value={value ?? ''} type={inputType} onChange={(e) => onChange(e.target.value)} />
}

/**
 * One item in a create node, moved by its header: a new one (its type chosen in the header, its properties typed in)
 * or an existing one dropped in. Either may start a link, one button per link its type has; while a link is being
 * made, a tile that could be its far end is lit and the rest are dimmed. reasons: what the request still needs of it.
 */
function CreateTileView({ tile, schema, types, reasons, linking, onMove, onFocus, onRemove, onChooseType, onValue, onStartLink, onSize }) {
  const ref = useReportedSize(onSize)
  const isDraft = tile.kind === 'draft'
  const typeName = isDraft ? tile.typeName : tile.item.itemType
  const type = schema.items.find((t) => t.name === typeName)
  const header = (
    <create-tile-header style={typeName ? { background: typeColor(typeName) } : undefined} onPointerDown={(e) => dragNode(e, onFocus, onMove)}>
      {isDraft ? (
        <>
          <span>New</span>
          <Select value={tile.typeName} onChange={(e) => onChooseType(e.target.value)} aria-label="Item type">
            <option value="">choose a type…</option>
            {types.map((t) => (
              <option key={t.name} value={t.name}>
                {t.name}
              </option>
            ))}
          </Select>
        </>
      ) : (
        <span>{typeName}</span>
      )}
      <IconButton icon="x" label={isDraft ? 'Remove this new item' : `Remove ${tile.item.displayLabel}`} onClick={onRemove} />
    </create-tile-header>
  )
  return (
    <create-tile
      ref={ref}
      data-tile-id={tile.id}
      style={{ left: tile.x, top: tile.y, zIndex: tile.z }}
      onPointerDown={onFocus}
      data-target={linking?.targets.has(tile.id) ? '' : undefined}
      data-dim={linking && !linking.targets.has(tile.id) && linking.from !== tile.id ? '' : undefined}
      data-existing={isDraft ? undefined : ''}
    >
      {header}
      <create-tile-body>
        {!isDraft && <span className="create-tile-label">{tile.item.displayLabel}</span>}
        {isDraft &&
          type?.properties.map((p) => (
            <create-field key={p.name}>
              <Field property={p} value={tile.values[p.name]} onChange={(v) => onValue(p.name, v)} />
              <Reasons reasons={reasons?.[p.name]} />
            </create-field>
          ))}
        {Object.keys(type?.links ?? {}).map((name) => (
          <create-tile-link key={name}>
            <Button variant="ghost-secondary" icon="plus" onClick={() => onStartLink(name)}>
              Link {name}
            </Button>
            <Reasons reasons={reasons?.[`link:${name}`]} />
          </create-tile-link>
        ))}
      </create-tile-body>
    </create-tile>
  )
}

export default CreateTileView

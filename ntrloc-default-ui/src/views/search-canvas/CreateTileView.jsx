/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
import Button from '@ntrloc/ui-controls/button/Button'
import IconButton from '@ntrloc/ui-controls/icon-button/IconButton'
import Input from '@ntrloc/ui-controls/input/Input'
import Select from '@ntrloc/ui-controls/select/Select'
import Switch from '@ntrloc/ui-controls/switch/Switch'
import { useEffect, useState } from 'react'
import { fetchItem } from '../../global/api'
import DisplayMenuView from './DisplayMenuView'
import { defaultDisplay, displayOptions } from './displayChoice'
import { dragNode } from './dragNode'
import { ItemDetails } from './ResultTileView'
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
 * An existing item as it came in: what it showed where it was dragged from, with its own Display menu to show more or
 * less of it. A linked item, which came with no more than its label, loads in full.
 */
function ExistingDetails({ tile, schema, type, onDisplay, onPullOut }) {
  const [item, setItem] = useState(tile.display ? tile.item : null)
  const [error, setError] = useState(null)
  const display = tile.display ?? defaultDisplay(displayOptions(schema, type))
  const needsLoading = !tile.display
  useEffect(() => {
    if (!needsLoading) return
    fetchItem(tile.item.itemType, tile.item.itemId).then(setItem, (e) => setError(e.message))
    // Loads once, as it came in; choosing what to display afterwards doesn't load it again.
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [tile.item.itemType, tile.item.itemId])
  return (
    <>
      <item-node-label-row>
        <item-node-label>{(item ?? tile.item).displayLabel}</item-node-label>
        <DisplayMenuView options={displayOptions(schema, type)} display={display} onChange={onDisplay} />
      </item-node-label-row>
      {item ? <ItemDetails item={item} display={display} pullOutLinked={(linked) => onPullOut(linked, null)} /> : <p className="search-node-none">{error ?? 'Loading…'}</p>}
    </>
  )
}

/**
 * One item in a create node, moved by its header: a new one (its type chosen in the header, its properties typed in)
 * or an existing one dropped in. Either may start a link, one button per link its type has; while a link is being
 * made, a tile that could be its far end is lit and the rest are dimmed. reasons: what the request still needs of it.
 */
function CreateTileView({ tile, schema, types, reasons, linking, onMove, onFocus, onRemove, onChooseType, onValue, onDisplay, onPullOut, onStartLink, onSize }) {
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
        {!isDraft && <ExistingDetails tile={tile} schema={schema} type={type} onDisplay={onDisplay} onPullOut={onPullOut} />}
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

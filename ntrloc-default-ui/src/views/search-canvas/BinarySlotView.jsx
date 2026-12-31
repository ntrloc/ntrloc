/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
import { useRef, useState } from 'react'
import Button from '@ntrloc/ui-controls/button/Button'
import IconButton from '@ntrloc/ui-controls/icon-button/IconButton'
import { addAsBinary, newBinaryAdd } from './binaryModel'
import { BinaryTile } from './BinaryTileView'
import { PropertyFields } from './FieldView'
import { propertyTree } from './propertyTree'
import { StoredBinaryPicker } from './StoredBinaryPickerView'

/** A binary link's `accepts` (a binary type, such as "image") as a file input's accept. */
const acceptOf = (accepts) => (accepts === 'image' ? 'image/*' : undefined)

/**
 * What a binary link is to attach, pending until the change is saved (adds: binaryModel.newBinaryAdd), each with its
 * binary link's properties as fields, and while there's room (room: how many more it takes, null for any number), a way
 * to add more: a file chosen or dropped on it, or a stored binary picked (exclude: binaryIds already there). link: the
 * binary link's definition (accepts, properties, groups). label: shown over it, when it's on its own (a draft's).
 */
function BinarySlotView({ name, label, link, itemType, adds, room, exclude, onAdd, onRemove, onValue }) {
  const input = useRef(null)
  const [over, setOver] = useState(false)
  const open = room === null || room === undefined || room > 0
  const tree = propertyTree(link?.properties, link?.groups)
  const take = (files) => {
    const chosen = [...files].slice(0, open && room != null ? room : undefined)
    if (chosen.length) onAdd(chosen.map((file) => newBinaryAdd({ file })))
  }
  return (
    <binary-slot
      data-over={over ? '' : undefined}
      onDragOver={(e) => {
        if (!open || !e.dataTransfer.types.includes('Files')) return
        e.preventDefault()
        e.stopPropagation()
        e.dataTransfer.dropEffect = 'copy'
        setOver(true)
      }}
      onDragLeave={() => setOver(false)}
      onDrop={(e) => {
        if (!e.dataTransfer.files.length) return
        e.preventDefault()
        e.stopPropagation()
        setOver(false)
        if (open) take(e.dataTransfer.files)
      }}
    >
      {label && <span className="binary-slot-name">{label}</span>}
      {adds.map((add) => (
        <binary-slot-file key={add.key}>
          <binary-slot-file-row>
            <BinaryTile binary={addAsBinary(add)} label={add.file?.name} />
            <IconButton icon="x" label={`Remove ${add.file?.name ?? 'this binary'}`} onClick={() => onRemove(add.key)} />
          </binary-slot-file-row>
          <PropertyFields tree={tree} valueAt={(path) => add.values[path]} onChange={(path, v) => onValue(add.key, path, v)} />
        </binary-slot-file>
      ))}
      {open && (
        <binary-slot-actions>
          <Button variant="ghost-secondary" icon="plus" onClick={() => input.current.click()}>
            Choose file…
          </Button>
          <StoredBinaryPicker itemType={itemType} binaryLink={name} exclude={exclude} onPick={(binary) => onAdd([newBinaryAdd({ binary })])} />
          <span className="binary-slot-hint">or drop a file here</span>
          <input
            ref={input}
            type="file"
            className="binary-slot-input"
            aria-label={`Choose a file for ${name}`}
            accept={acceptOf(link?.accepts)}
            multiple={room == null || room > 1}
            onChange={(e) => {
              take(e.target.files)
              e.target.value = ''
            }}
          />
        </binary-slot-actions>
      )}
    </binary-slot>
  )
}

export default BinarySlotView

/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
import { useRef, useState } from 'react'
import Button from '@ntrloc/ui-controls/button/Button'
import IconButton from '@ntrloc/ui-controls/icon-button/IconButton'

/** A binary link's `accepts` (a binary type, such as "image") as a file input's accept. */
const acceptOf = (accepts) => (accepts === 'image' ? 'image/*' : undefined)

/**
 * One binary link of a new item: the files chosen for it, shown from the local file (uploaded only when the change is
 * saved), and room for more while it holds fewer than its max. Files are chosen, or dropped on it.
 */
function BinarySlotView({ name, link, files, onAdd, onRemove }) {
  const input = useRef(null)
  const [over, setOver] = useState(false)
  const room = link.max == null || files.length < link.max
  const take = (list) => {
    const chosen = [...list].slice(0, link.max == null ? undefined : link.max - files.length)
    if (chosen.length) onAdd(chosen)
  }
  return (
    <binary-slot
      data-over={over ? '' : undefined}
      onDragOver={(e) => {
        if (!room || !e.dataTransfer.types.includes('Files')) return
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
        if (room) take(e.dataTransfer.files)
      }}
    >
      <span className="binary-slot-name">{name}</span>
      {files.map((f) => (
        <binary-slot-file key={f.key}>
          {f.file.type.startsWith('image/') ? <img src={f.url} alt={f.file.name} /> : <span>{f.file.name}</span>}
          <IconButton icon="x" label={`Remove ${f.file.name}`} onClick={() => onRemove(f.key)} />
        </binary-slot-file>
      ))}
      {room && (
        <>
          <Button variant="ghost-secondary" icon="plus" onClick={() => input.current.click()}>
            Choose file…
          </Button>
          <span className="binary-slot-hint">or drop one here</span>
          <input
            ref={input}
            type="file"
            className="binary-slot-input"
            aria-label={`Choose a file for ${name}`}
            accept={acceptOf(link.accepts)}
            multiple={link.max == null || link.max - files.length > 1}
            onChange={(e) => {
              take(e.target.files)
              e.target.value = ''
            }}
          />
        </>
      )}
    </binary-slot>
  )
}

export default BinarySlotView

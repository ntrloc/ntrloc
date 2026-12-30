/*
 * SPDX-FileCopyrightText: 2026 Ntrloc LLC and contributors
 * SPDX-License-Identifier: Apache-2.0
 */
import { useState } from 'react'
import Button from '@ntrloc/ui-controls/button/Button'
import Dialog from '@ntrloc/ui-controls/dialog/Dialog'
import Input from '@ntrloc/ui-controls/input/Input'
import ChoiceField from './ChoiceField'
import './PropertyEditDialog.css'
import './LinkEditDialog.css'

const WHOLE_NUMBER = /^\d+$/

const toDraft = (values) => ({
  name: values.name,
  description: values.description ?? '',
  min: String(values.minCardinality ?? 0),
  max: values.maxCardinality == null ? '' : String(values.maxCardinality),
  accepts: values.accepts ?? '',
})

/** What's wrong with the draft, or null. A blank maximum means any number. */
function problem(draft) {
  if (draft.name.trim() === '') return 'This binary link needs a name.'
  if (!WHOLE_NUMBER.test(draft.min.trim())) return 'Its minimum must be a whole number.'
  const max = draft.max.trim()
  if (max === '') return null
  if (!WHOLE_NUMBER.test(max) || Number(max) < 1) return 'Its maximum must be blank (any) or at least 1.'
  if (Number(max) < Number(draft.min)) return "Its maximum can't be less than its minimum."
  return null
}

const toValues = (draft) => ({
  name: draft.name.trim(),
  description: draft.description.trim(),
  minCardinality: Number(draft.min.trim()),
  maxCardinality: draft.max.trim() === '' ? null : Number(draft.max.trim()),
  accepts: draft.accepts || null,
})

// Creates a binary link (`isNew`) or edits one: its name, description, how many binaries an item holds through it,
// and the binary type or trait it accepts (`acceptOptions`; '' for any binary). Properties are added once it's in the
// list, as a link's are. Apply hands the values back to the pending edits, once they're valid; problems show once
// something has been changed.
function BinaryLinkEditDialog({ isNew = false, acceptOptions, values, onApply, onCancel }) {
  const [draft, setDraft] = useState(() => toDraft(values))
  const [touched, setTouched] = useState(false)
  const change = (key) => (value) => {
    setTouched(true)
    setDraft((d) => ({ ...d, [key]: value }))
  }
  const error = problem(draft)

  return (
    <Dialog
      title={isNew && !values.name ? 'New binary link' : `Edit binary link ${values.name}`}
      onCancel={onCancel}
      actions={
        <>
          <Button variant="ghost-secondary" onClick={onCancel}>
            Cancel
          </Button>
          <Button variant="secondary" disabled={Boolean(error)} onClick={() => onApply(toValues(draft))}>
            Apply
          </Button>
        </>
      }
    >
      <link-edit-fields>
        <property-edit-fields>
          <Input name="Name" autoFocus value={draft.name} onChange={(e) => change('name')(e.target.value)} />
          <Input name="Description" value={draft.description} onChange={(e) => change('description')(e.target.value)} />
          <ChoiceField
            name="Accepts"
            options={acceptOptions}
            value={draft.accepts}
            onChange={change('accepts')}
            placeholder="Any binary"
          />
          <Input name="Minimum" inputMode="numeric" value={draft.min} onChange={(e) => change('min')(e.target.value)} />
          <Input
            name="Maximum"
            inputMode="numeric"
            placeholder="Any"
            value={draft.max}
            onChange={(e) => change('max')(e.target.value)}
          />
        </property-edit-fields>
      </link-edit-fields>
      {error && touched && <p className="property-edit-error">{error}</p>}
    </Dialog>
  )
}

export default BinaryLinkEditDialog
